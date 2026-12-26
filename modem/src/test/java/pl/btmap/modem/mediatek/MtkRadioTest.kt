package pl.btmap.modem.mediatek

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
import pl.btmap.modem.LinkUse
import pl.btmap.modem.ModemCell
import java.io.ByteArrayOutputStream
import java.io.IOException

class MtkRadioTest {

    private fun hex(s: String) = s.split(" ").filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()

    /** Allocations as recorded on a POCO X6 Pro (with another RNTI): one stream on the PCell, two on the SCell. */
    private val oneStream = hex("d4 04 80 01 34 12 08 40 51 1e 20 19 40 2f 04 00 20 00 00 00")
    private val twoStreams = hex("f6 5c 8a 0c 34 12 10 80 71 50 60 c8 40 54 0c 00 00 00 00 00 49 89 b0 c8 00 77 1e 00 11 00 00 00")

    private fun record(id: Int, body: ByteArray, sim: Int = 1): ByteArray {
        val size = 20 + body.size
        val again = size + 10
        val id2 = id + (again shr 8)
        val head = intArrayOf(
            0x11, size and 0xFF, size shr 8, 0, 0x08 or (sim shl 4), 0x0A, id and 0xFF, id shr 8,
            0x19 + (sim shl 4), again and 0xFF, id2 and 0xFF, id2 shr 8, 1, 2, 3, 4, 5, 6, 7, 8,
        )
        return ByteArray(20) { head[it].toByte() } + body
    }

    private fun lte(vararg allocations: ByteArray, version: Int = 4, sim: Int = 1): ByteArray =
        record(0x700D, byteArrayOf(version.toByte(), 0, 0x40, 8, allocations.size.toByte(), 0, 0, 0) + allocations.reduce { a, b -> a + b }, sim)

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
        val mimo = MtkRadio()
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
            val mimo = MtkRadio()
            stream.toByteArray().toList().chunked(step).forEach { mimo.feed(it.toByteArray()) }
            assertEquals("step $step", 30, mimo.records)
        }
    }

    @Test fun recordThatDoesNotAddUpIsDropped() {
        val mimo = MtkRadio()
        val damaged = lte(oneStream, twoStreams).also { it[20 + 4] = 3 }
        val unknownVersion = lte(oneStream, version = 6)
        repeat(30) { mimo.feed(damaged); mimo.feed(unknownVersion) }
        mimo.feed(ByteArray(64))
        assertEquals(0, mimo.records)
        assertEquals(60, mimo.rejected)
        assertTrue(mimo.carriers().isEmpty())
    }

    @Test fun nrLayersCountFromOne() {
        val mimo = MtkRadio()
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
        val mimo = MtkRadio()
        repeat(25) { mimo.feed(nr(1, layers = 3, modulation = 1, mcs = 12)) }
        assertEquals(mapOf(3 to 1.0), mimo.carriers().single().layers)
    }

    @Test fun nothingIsShownWhenModulationAndMcsDisagree() {
        val mimo = MtkRadio()
        repeat(100) { mimo.feed(nr(5, layers = 2, modulation = it % 4, mcs = it % 29)) }
        assertEquals(100, mimo.records)
        assertTrue(mimo.carriers().isEmpty())
    }

    private fun carrier(band: Int, primary: Boolean) = Carrier(
        Rat.LTE, primary, Band(Rat.LTE, band, "B$band", null), null, null, 20_000, CarrierSource.REPORTED, null,
    )

    @Test fun bandIsNamedOnlyWhenCertain() {
        fun lte(index: Int) = LinkUse(Rat.LTE, index, 100, mapOf(2 to 1.0), mapOf(6 to 1.0))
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
        val mimo = MtkRadio()
        mimo.feed(lte(oneStream, twoStreams))
        assertTrue(mimo.carriers().isEmpty())
    }

    @Test fun snappyLiteralsAndCopies() {
        // "abcd", then 8 bytes copied from 4 back (overlapping), then a literal.
        val packed = hex("0e 0c 61 62 63 64 11 04 04 78 79")
        assertArrayEquals("abcdabcdabcdxy".toByteArray(), MtkLogFile.snappy(packed, 14))
        // A run: one zero copied over itself (2-byte offset).
        assertArrayEquals(ByteArray(65), MtkLogFile.snappy(hex("41 00 00 fe 01 00"), 65))
        assertThrows(IOException::class.java) { MtkLogFile.snappy(hex("04 0d 05"), 4) }
        assertThrows(IOException::class.java) { MtkLogFile.snappy(packed, 15) }
    }

    @Test fun recordingIsUnpackedBlockByBlock() {
        val header = "MUZ".toByteArray() + hex("1a 01 04 00 02 00 01 00 a0 07 00") + "MT6897".toByteArray() + hex("00 00 04 00") + "MUZ".toByteArray() + hex("1a")
        val block = hex("0e 00 00 0b 00 00 0e 0c 61 62 63 64 11 04 04 78 79")
        val out = ArrayList<String>()
        assertEquals(2, MtkLogFile.read((header + block + block).inputStream()) { out += String(it) })
        assertEquals(listOf("abcdabcdabcdxy", "abcdabcdabcdxy"), out)
        // Cut off in the second block: the first one still counts.
        assertEquals(1, MtkLogFile.read((header + block + block.copyOf(9)).inputStream()) {})
        assertThrows(IOException::class.java) { MtkLogFile.read(ByteArray(64).inputStream()) {} }
    }

    /** Records as a POCO X6 Pro wrote them, with other cells put in. */
    private fun serving(sim: Int, index: Int, pci: Int, channel: Int, vararg measurements: String): ByteArray {
        val head = byteArrayOf(
            4, pci.toByte(), ((pci shr 8) or (index shl 1)).toByte(), 0,
            channel.toByte(), (channel shr 8).toByte(), (channel shr 16).toByte(), (measurements.size shl 3).toByte(),
        )
        return record(0x7001, head + measurements.map(::hex).fold(ByteArray(0)) { a, b -> a + b }, sim)
    }

    private val servedWeaker = "18 e2 85 0f 90 ff 90 ff 8b ff f7 f7 f6 00 99 ff 99 ff 93 ff 07 07 05 00 a7 ff a7 ff ab ff ab ff"
    private val served = "e6 85 0f 2b 91 ff 91 ff 8b ff f6 f6 f7 00 99 ff 99 ff 93 ff 05 05 05 00 a8 ff a0 ff a0 ff ab ff"

    private fun neighbours(sim: Int, channel: Int, groups: Int, body: String): ByteArray =
        record(0x7002, byteArrayOf(3, channel.toByte(), (channel shr 8).toByte(), 0, groups.toByte(), 0, 0, 0) + hex(body), sim)

    private val twoNeighbours = "9a e6 00 03 be 00 00 00 80 ff 7b ff 80 ff ee ec ee 00 93 ff 90 ff 93 ff 00 f9 f6 f9 " +
        "88 01 00 00 7f ff 7f ff 7f ff ef ef ed 00 93 ff 90 ff 93 ff 00 fc fc f9"

    @Test fun cellsOfBothSims() {
        val radio = MtkRadio()
        radio.feed(serving(1, 0, 301, 1300, servedWeaker, served) + serving(1, 1, 7, 3500, served) + serving(2, 0, 95, 6300, served))
        radio.feed(neighbours(2, 1500, 1, twoNeighbours) + neighbours(1, 1300, 2, "$twoNeighbours 99 e6 00 03 06 01 00 00 82 ff 82 ff 7c ff eb e9 eb 00 99 ff 99 ff 91 ff 00 f6 f4 f6"))
        assertEquals(5, radio.records)
        val cells = radio.cells()
        assertEquals(ModemCell(0, 1300, 301, -111, -10, 5, 0), cells.first())
        assertEquals(listOf(0, 1, 0), cells.filter { it.carrier != null }.map { it.carrier })
        assertEquals(
            listOf(ModemCell(1, 1500, 190, -128, -18, -7), ModemCell(1, 1500, 392, -129, -17, -4)),
            cells.filter { it.slot == 1 && it.carrier == null },
        )
        assertEquals(listOf(190, 392, 262), cells.filter { it.slot == 0 && it.carrier == null }.map { it.physicalId })
        assertEquals(3, cells.first().toCell(0).identity.band?.number)
    }

    @Test fun cellRecordsThatDoNotAddUpAreDropped() {
        val radio = MtkRadio()
        radio.feed(neighbours(1, 1300, 2, twoNeighbours))
        radio.feed(neighbours(1, 1300, 1, twoNeighbours.replace("9a e6", "9b e6")))
        // One measurement announced as two.
        radio.feed(serving(1, 0, 301, 1300, served).also { it[20 + 7] = (2 shl 3).toByte() })
        assertEquals(0, radio.records)
        assertTrue(radio.cells().isEmpty())
    }

    @Test fun antennaWithoutMeasurementIsNoCell() {
        val radio = MtkRadio()
        radio.feed(neighbours(1, 1300, 1, "99 e6 00 03 06 01 00 00 ff 7f ff 7f ff 7f eb e9 eb 00 99 ff 99 ff 91 ff 00 f6 f4 f6"))
        assertEquals(1, radio.records)
        assertTrue(radio.cells().isEmpty())
    }

    @Test fun placeholderDoesNotReplaceAMeasuredSinr() {
        val radio = MtkRadio()
        val unmeasured = served.replace("05 05 05 00 a8", "28 28 28 00 a8")
        radio.feed(serving(1, 1, 3, 3526, unmeasured))
        assertNull(radio.cells().single().sinr)
        radio.feed(serving(1, 1, 3, 3526, served) + serving(1, 1, 3, 3526, unmeasured))
        assertEquals(5, radio.cells().single().sinr)
    }

    @Test fun simsAreNotMixed() {
        val radio = MtkRadio()
        repeat(30) { radio.feed(lte(oneStream) + lte(twoStreams, twoStreams, sim = 2)) }
        assertEquals(listOf(0 to 30), radio.carriers(0).map { it.index to it.blocks })
        assertEquals(listOf(1 to 60), radio.carriers(1).map { it.index to it.blocks })
    }

    @Test fun carriersKnowTheirCellAndDamagedBlocks() {
        val radio = MtkRadio()
        // Bit 64 of an allocation: the block arrived whole.
        val damaged = oneStream.clone().also { it[8] = (it[8].toInt() and 0xFE).toByte() }
        val whole = oneStream.clone().also { it[8] = (it[8].toInt() or 1).toByte() }
        radio.feed(serving(1, 0, 301, 1300, served) + serving(1, 1, 7, 3500, served))
        repeat(95) { radio.feed(lte(whole, twoStreams)) }
        assertNull(radio.carriers().first().errors) // too few blocks for a percentage
        repeat(5) { radio.feed(lte(damaged, twoStreams)) }
        val (pcell, scell) = radio.carriers()
        assertEquals(1300 to 301, pcell.channel to pcell.physicalId)
        assertEquals(3500 to 7, scell.channel to scell.physicalId)
        assertEquals(0.05, pcell.errors!!, 1e-9)
        // Handed over while recording: which of the two cells the blocks came from is not known.
        radio.feed(serving(1, 0, 302, 1300, served))
        assertNull(radio.carriers().first().channel)
    }

    @Test fun uplinkModulationAgreesWithItsTable() {
        fun grants(vararg mcs: Int, modulation: (Int) -> Int) = record(0x700A, byteArrayOf(1, mcs.size.toByte(), 0, 0) + mcs.map { m ->
            ByteArray(28).also { b ->
                val v = 1 or (m shl 1) or (modulation(m) shl 22)
                for (k in 0..3) b[4 + k] = (v shr (8 * k)).toByte()
            }
        }.reduce { a, b -> a + b })
        val radio = MtkRadio()
        repeat(30) { radio.feed(lte(oneStream) + grants(3, 10, 11, 14, 30) { if (it in 11..20) 1 else 0 }) }
        assertEquals(mapOf(2 to 0.5, 4 to 0.5), radio.carriers().single().uplinkModulation)
        val wrong = MtkRadio()
        repeat(30) { wrong.feed(lte(oneStream) + grants(3, 10, 11, 14) { 2 }) }
        assertTrue(wrong.carriers().single().uplinkModulation.isEmpty())
    }

    @Test fun pieceOfARecordingIsReadFromItsFirstWholeBlock() {
        val block = hex("0e 00 00 0b 00 00 0e 0c 61 62 63 64 11 04 04 78 79")
        val out = ArrayList<String>()
        assertEquals(2, MtkLogFile.readPart((block.copyOfRange(5, block.size) + block + block + block.copyOf(9)).inputStream()) { out += String(it) })
        assertEquals(listOf("abcdabcdabcdxy", "abcdabcdabcdxy"), out)
    }

    @Test fun marksBetweenBlocksAreSkipped() {
        val block = hex("0e 00 00 0b 00 00 0e 0c 61 62 63 64 11 04 04 78 79")
        val mark = hex("32 18 00 00 1a 00 00 18 5c ac ca ef 10 08 00 00 00 10 00 57 00 b4 ca b8 10 00 00 00 00 00 00 00")
        val file = "MUZ".toByteArray() + byteArrayOf(0x1A) + ByteArray(20) + "MUZ".toByteArray() + byteArrayOf(0x1A)
        assertEquals(3, MtkLogFile.read((file + block + mark + block + block).inputStream()) {})
    }

    /** A block is found wherever the reads of the input happen to end. */
    @Test fun blocksLongerThanOneRead() {
        // One literal of 200 000 bytes: sizes, then the tag of a literal with a 3-byte length.
        val text = ByteArray(200_000) { (it * 7).toByte() }
        val packed = byteArrayOf(0xC0.toByte(), 0x9A.toByte(), 0x0C, (62 shl 2).toByte(), 0x3F, 0x0D, 0x03) + text
        fun u24(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte())
        val data = u24(text.size) + u24(packed.size) + packed
        val slow = object : java.io.InputStream() {
            val all = (data + data + data + data).inputStream()
            override fun read() = all.read()
            override fun read(b: ByteArray, off: Int, len: Int) = all.read(b, off, minOf(len, 777))
        }
        assertEquals(4, MtkLogFile.readPart(slow) { assertTrue(it.contentEquals(text)) })
    }

    /** Runs only where a recording, or a piece of one, is given: BTMAP_MUXZ=/path/to/file.muxz. */
    @Test fun realRecording() {
        val path = System.getenv("BTMAP_MUXZ") ?: return
        val mimo = MtkRadio()
        val start = System.nanoTime()
        val blocks = java.io.File(path).inputStream().use { if (path.endsWith(".muxz")) MtkLogFile.read(it, mimo::feed) else MtkLogFile.readPart(it, mimo::feed) }
        println("blocks $blocks records ${mimo.records} rejected ${mimo.rejected} in ${(System.nanoTime() - start) / 1_000_000} ms")
        mimo.carriers().forEach(::println)
        mimo.cells().forEach(::println)
        assertTrue(mimo.carriers().isNotEmpty())
    }
}
