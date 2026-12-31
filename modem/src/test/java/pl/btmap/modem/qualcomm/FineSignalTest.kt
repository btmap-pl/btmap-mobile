package pl.btmap.modem.qualcomm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.Rat
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FineSignalTest {
    private class Bytes {
        val b: ByteBuffer = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        fun u8(vararg v: Int) = apply { v.forEach { b.put(it.toByte()) } }
        fun u16(vararg v: Int) = apply { v.forEach { b.putShort(it.toShort()) } }
        fun u32(v: Int) = apply { b.putInt(v) }
        fun hex(limit: Int = b.position()) = b.array().take(limit).joinToString("") { "%02x".format(it) }
    }

    private fun tlv(id: Int, value: Bytes): String = Bytes().u8(id).u16(value.b.position()).hex() + value.hex()

    private val ok = tlv(0x02, Bytes().u16(0, 0))

    /** Serving PCI 100 on EARFCN 1300 with a neighbour, and one cell on EARFCN 6350. */
    private val sameChannel = tlv(0x13, Bytes().u8(0, 0x62, 0xF0, 0x60).u16(12345).u32(24102 * 256 + 1).u16(1300, 100).u8(5, 10, 0, 12).u8(2).u16(100, -112, -972, -654, 30).u16(207, -165, -1083, -790, 10))
    private val otherChannels = tlv(0x14, Bytes().u8(0).u8(1).u16(6350).u8(1, 2, 3).u8(1).u16(100, -98, -884, -601, 0))

    @Test fun `4G cells come with tenths, SINR with the serving one only`() {
        val reader = FineSignalReader()
        assertNull(reader.line("0045 0 0 $ok"))
        assertNull(reader.line("0043 0 0 $ok$sameChannel$otherChannels"))
        val cells = reader.line("004f 0 0 $ok" + tlv(0x14, Bytes().u8(-65, -11).u16(-97, 124)))!!
        assertEquals(
            listOf(
                FineSignal(Rat.LTE, 100, 1300, rsrp = -972, rsrq = -112, rssi = -654, sinr = 124),
                FineSignal(Rat.LTE, 207, 1300, rsrp = -1083, rsrq = -165, rssi = -790),
                FineSignal(Rat.LTE, 100, 6350, rsrp = -884, rsrq = -98, rssi = -601),
            ), cells,
        )
    }

    @Test fun `5G cell with its channel`() {
        val nr = tlv(0x2E, Bytes().u32(640_000)) + tlv(0x2F, Bytes().u8(0x62, 0xF0, 0x60, 1, 2, 3).u32(1).u32(0).u16(501, -108, -915, 183))
        val reader = FineSignalReader()
        reader.line("0043 0 0 $ok$nr")
        assertEquals(listOf(FineSignal(Rat.NR, 501, 640_000, -915, -108, null, 183)), reader.line("004f 0 0 $ok" + tlv(0x17, Bytes().u16(-92, 183))))
    }

    @Test fun `what was not measured is left out`() {
        val reader = FineSignalReader()
        val empty = tlv(0x2F, Bytes().u8(0, 0, 0, 0, 0, 0).u32(0).u32(0).u16(0, -32768, -32768, -32768))
        reader.line("0043 0 0 $ok$empty")
        assertEquals(emptyList<FineSignal>(), reader.line("004f 0 0 $ok" + tlv(0x17, Bytes().u16(-32768, -32768))))
        // 5G beside 4G on a modem that does not name the cell.
        reader.line("0043 0 0 $ok$sameChannel")
        assertEquals(FineSignal(Rat.NR, null, null, sinr = 95), reader.line("004f 0 0 $ok" + tlv(0x17, Bytes().u16(-101, 95)))!!.last())
    }

    @Test fun `a refusal clears the cells and half an answer adds none by mistake`() {
        val reader = FineSignalReader()
        reader.line("0043 0 0 $ok$sameChannel")
        reader.line("0043 1 74 " + tlv(0x02, Bytes().u16(1, 74)))
        assertEquals(emptyList<FineSignal>(), reader.line("004f 1 74 "))
        // The list says two cells and holds one and a half.
        val value = Bytes().u8(0, 0, 0, 0).u16(1).u32(1).u16(1300, 100).u8(0, 0, 0, 0).u8(2).u16(100, -112, -972, -654, 30).u16(207, -165)
        reader.line("0043 0 0 $ok" + tlv(0x13, value))
        assertEquals(listOf(100), reader.line("004f 0 0 $ok")!!.map { it.pci })
        // The serving cell keeps its SINR even when the list leaves it out.
        reader.line("0043 0 0 $ok" + tlv(0x13, Bytes().u8(0, 0, 0, 0).u16(1).u32(1).u16(1300, 100).u8(0, 0, 0, 0).u8(0)))
        assertEquals(listOf(FineSignal(Rat.LTE, 100, 1300, sinr = -35)), reader.line("004f 0 0 $ok" + tlv(0x14, Bytes().u8(-65, -11).u16(-97, -35))))
        assertNull(reader.line("the modem did not answer 0043"))
        assertEquals(emptyList<FineSignal>(), FineSignalReader().line("004f 0 0 zz"))
    }

    @Test fun `a reading belongs to the cell with its PCI and channel`() {
        fun cell(rat: Rat, pci: Int, channel: Int?, role: CellRole = CellRole.NEIGHBOUR) = Cell(
            CellIdentity(rat = rat, plmn = null, cid = null, nodeId = null, localCellId = null, areaCode = null, physicalId = pci, channel = channel, band = null),
            CellSignal(), role, null, 0,
        )
        val lte = FineSignal(Rat.LTE, 100, 1300, -972)
        assertTrue(lte.isOf(cell(Rat.LTE, 100, 1300)))
        // Without a channel only the cell the phone is on is certain: the others reuse its PCI.
        assertTrue(lte.isOf(cell(Rat.LTE, 100, null, CellRole.PRIMARY)))
        assertFalse(lte.isOf(cell(Rat.LTE, 100, null, CellRole.SECONDARY)))
        assertFalse(lte.isOf(cell(Rat.LTE, 100, null)))
        assertFalse(lte.isOf(cell(Rat.LTE, 100, 6350)))
        assertFalse(lte.isOf(cell(Rat.NR, 100, 1300)))
        // Channels above 65535 come cut to 16 bits.
        assertTrue(FineSignal(Rat.LTE, 7, 66_500 and 0xFFFF).isOf(cell(Rat.LTE, 7, 66_500)))
        val unnamed = FineSignal(Rat.NR, null, null, sinr = 95)
        val first = cell(Rat.NR, 3, 640_000, CellRole.SECONDARY); val second = cell(Rat.NR, 4, 650_000, CellRole.SECONDARY); val neighbour = cell(Rat.NR, 5, 640_000)
        assertEquals(unnamed, listOf(lte, unnamed).of(first, listOf(first, neighbour)))
        assertNull(listOf(unnamed).of(neighbour, listOf(first, neighbour)))
        // Two 5G carriers: which of them it was measured on is not known.
        assertNull(listOf(unnamed).of(first, listOf(first, second)))
    }
}
