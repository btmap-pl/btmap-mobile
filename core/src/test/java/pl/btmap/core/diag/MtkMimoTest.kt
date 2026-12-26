package pl.btmap.core.diag

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.model.Band
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.CarrierSource
import pl.btmap.core.model.Rat
import java.io.ByteArrayOutputStream
import java.io.IOException

class MtkMimoTest {

    private fun hex(s: String) = s.split(" ").filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()

    /** Allocations as recorded on a POCO X6 Pro (with another RNTI): one stream on the PCell, two on the SCell. */
    private val oneStream = hex("d4 04 80 01 34 12 08 40 51 1e 20 19 40 2f 04 00 20 00 00 00")
    private val twoStreams = hex("f6 5c 8a 0c 34 12 10 80 71 50 60 c8 40 54 0c 00 00 00 00 00 49 89 b0 c8 00 77 1e 00 11 00 00 00")

    private fun record(id: Int, body: ByteArray): ByteArray {
        val size = 20 + body.size
        val again = size + 10
        val id2 = id + (again shr 8)
        val head = intArrayOf(
            0x11, size and 0xFF, size shr 8, 0, 0x18, 0x0A, id and 0xFF, id shr 8,
            0x29, again and 0xFF, id2 and 0xFF, id2 shr 8, 1, 2, 3, 4, 5, 6, 7, 8,
        )
        return ByteArray(20) { head[it].toByte() } + body
    }

    private fun lte(vararg allocations: ByteArray, version: Int = 4): ByteArray =
        record(0x700D, byteArrayOf(version.toByte(), 0, 0x40, 8, allocations.size.toByte(), 0, 0, 0) + allocations.reduce { a, b -> a + b })

    private fun nr(version: Int, layers: Int, modulation: Int, mcs: Int, valid: Boolean = true): ByteArray {
        val body = ByteArray(40)
        body[0] = version.toByte()
        fun put(bit: Int, count: Int, value: Int) {
            for (k in 0 until count) if ((value shr k) and 1 == 1) {
                val b = bit + k
                body[b shr 3] = (body[b shr 3].toInt() or (1 shl (b and 7))).toByte()
            }
        }
        put(160, 1, if (valid) 1 else 0)
        put(200, 2, modulation)
        put(if (version <= 2) 254 else 222, 2, layers - 1)
        put(if (version <= 2) 256 else 236, 5, mcs)
        return record(0x9009, body)
    }

    @Test fun layersOfEachLteCarrier() {
        val mimo = MtkMimo()
        repeat(15) { mimo.feed(ByteArray(33) { 0x15 } + lte(oneStream, twoStreams, oneStream, twoStreams)) }
        val (pcell, scell) = mimo.carriers()
        assertEquals(15, mimo.records)
        assertEquals(Triple(Rat.LTE, 0, 30), Triple(pcell.rat, pcell.index, pcell.blocks))
        assertEquals(mapOf(1 to 1.0), pcell.layers)
        assertEquals(mapOf(6 to 1.0), pcell.modulation) // MCS 18
        assertEquals(1, scell.index)
        assertEquals(mapOf(2 to 1.0), scell.layers)
        assertEquals(mapOf(2 to 0.5, 4 to 0.5), scell.modulation) // MCS 6 and 11
        assertEquals(2, scell.layersMax)
    }

    @Test fun recordsSplitBetweenBlocksAreRead() {
        val stream = ByteArrayOutputStream()
        repeat(30) { stream.write(byteArrayOf(0x11, 0, 0x0D, 0x70)); stream.write(lte(oneStream, twoStreams)) }
        for (step in listOf(1, 7, 19, 64)) {
            val mimo = MtkMimo()
            stream.toByteArray().toList().chunked(step).forEach { mimo.feed(it.toByteArray()) }
            assertEquals("step $step", 30, mimo.records)
        }
    }

    @Test fun recordThatDoesNotAddUpIsDropped() {
        val mimo = MtkMimo()
        val damaged = lte(oneStream, twoStreams).also { it[20 + 4] = 3 }
        val unknownVersion = lte(oneStream, version = 6)
        repeat(30) { mimo.feed(damaged); mimo.feed(unknownVersion) }
        mimo.feed(ByteArray(64))
        assertEquals(0, mimo.records)
        assertEquals(60, mimo.rejected)
        assertTrue(mimo.carriers().isEmpty())
    }

    @Test fun nrLayersCountFromOne() {
        val mimo = MtkMimo()
        repeat(30) { mimo.feed(nr(5, layers = 4, modulation = 3, mcs = 22)) }
        repeat(10) { mimo.feed(nr(5, layers = 2, modulation = 2, mcs = 15)) }
        repeat(50) { mimo.feed(nr(5, layers = 1, modulation = 0, mcs = 0, valid = false)) }
        val nr = mimo.carriers().single()
        assertEquals(Rat.NR, nr.rat)
        assertEquals(40, nr.blocks)
        assertEquals(mapOf(2 to 0.25, 4 to 0.75), nr.layers)
        assertEquals(4, nr.layersMain)
    }

    @Test fun olderNrRecordsKeepLayersElsewhere() {
        val mimo = MtkMimo()
        repeat(25) { mimo.feed(nr(1, layers = 3, modulation = 1, mcs = 12)) }
        assertEquals(mapOf(3 to 1.0), mimo.carriers().single().layers)
    }

    @Test fun nothingIsShownWhenModulationAndMcsDisagree() {
        val mimo = MtkMimo()
        repeat(100) { mimo.feed(nr(5, layers = 2, modulation = it % 4, mcs = it % 29)) }
        assertEquals(100, mimo.records)
        assertTrue(mimo.carriers().isEmpty())
    }

    private fun carrier(band: Int, primary: Boolean) = Carrier(
        Rat.LTE, primary, Band(Rat.LTE, band, "B$band", null), null, null, 20_000, CarrierSource.REPORTED, null,
    )

    @Test fun bandIsNamedOnlyWhenCertain() {
        fun lte(index: Int) = MimoCarrier(Rat.LTE, index, 100, mapOf(2 to 1.0), mapOf(6 to 1.0))
        val two = listOf(carrier(3, true), carrier(8, false))
        assertEquals(3, lte(0).bandIn(two, two)?.number)
        assertEquals(8, lte(1).bandIn(two, two)?.number)
        // PCell and SCell swapped while measuring.
        val swapped = listOf(carrier(8, true), carrier(3, false))
        assertNull(lte(0).bandIn(two, swapped))
        assertNull(lte(1).bandIn(two, swapped))
        // Two SCells: which of them is the modem's number 1 is not known.
        val three = two + carrier(1, false)
        assertEquals(3, lte(0).bandIn(three, three)?.number)
        assertNull(lte(1).bandIn(three, three))
    }

    @Test fun fewBlocksAreNotEnough() {
        val mimo = MtkMimo()
        mimo.feed(lte(oneStream, twoStreams))
        assertTrue(mimo.carriers().isEmpty())
    }

    @Test fun snappyLiteralsAndCopies() {
        // "abcd", then 8 bytes copied from 4 back (overlapping), then a literal.
        val packed = hex("0e 0c 61 62 63 64 11 04 04 78 79")
        assertArrayEquals("abcdabcdabcdxy".toByteArray(), MtkModemLog.snappy(packed, 14))
        // A run: one zero copied over itself (2-byte offset).
        assertArrayEquals(ByteArray(65), MtkModemLog.snappy(hex("41 00 00 fe 01 00"), 65))
        assertThrows(IOException::class.java) { MtkModemLog.snappy(hex("04 0d 05"), 4) }
        assertThrows(IOException::class.java) { MtkModemLog.snappy(packed, 15) }
    }

    @Test fun recordingIsUnpackedBlockByBlock() {
        val header = "MUZ".toByteArray() + hex("1a 01 04 00 02 00 01 00 a0 07 00") + "MT6897".toByteArray() + hex("00 00 04 00") + "MUZ".toByteArray() + hex("1a")
        val block = hex("0e 00 00 0b 00 00 0e 0c 61 62 63 64 11 04 04 78 79")
        val out = ArrayList<String>()
        assertEquals(2, MtkModemLog.read((header + block + block).inputStream()) { out += String(it) })
        assertEquals(listOf("abcdabcdabcdxy", "abcdabcdabcdxy"), out)
        // Cut off in the second block: the first one still counts.
        assertEquals(1, MtkModemLog.read((header + block + block.copyOf(9)).inputStream()) {})
        assertThrows(IOException::class.java) { MtkModemLog.read(ByteArray(64).inputStream()) {} }
    }

    /** Runs only where a recording is given: BTMAP_MUXZ=/path/to/file.muxz. */
    @Test fun realRecording() {
        val path = System.getenv("BTMAP_MUXZ") ?: return
        val mimo = MtkMimo()
        val start = System.nanoTime()
        val blocks = java.io.File(path).inputStream().use { MtkModemLog.read(it, mimo::feed) }
        println("blocks $blocks records ${mimo.records} rejected ${mimo.rejected} in ${(System.nanoTime() - start) / 1_000_000} ms")
        mimo.carriers().forEach(::println)
        assertTrue(mimo.carriers().isNotEmpty())
    }
}
