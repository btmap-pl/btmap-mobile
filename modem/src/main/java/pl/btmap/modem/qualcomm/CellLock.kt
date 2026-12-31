package pl.btmap.modem.qualcomm

import pl.btmap.core.model.Rat
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A cell a Qualcomm modem is held to. [channel] is the EARFCN or the NR-ARFCN; without a [pci] every
 * 5G cell of the channel will do, which 4G has no such lock for. 5G also needs [band] and [scsKhz].
 */
data class LockCell(val rat: Rat, val channel: Int, val pci: Int?, val band: Int? = null, val scsKhz: Int = 15)

/** What the modem says it is held to. */
data class ModemLock(
    val cells: List<LockCell>,
    /** The modem gave only the last 16 bits of the EARFCNs. */
    val shortChannels: Boolean = false,
) {
    /** Whether [cell] is among [cells], as far as the modem tells. */
    fun holds(cell: LockCell): Boolean = cells.any {
        it.rat == cell.rat && it.pci == cell.pci &&
            (it.channel == cell.channel || shortChannels && cell.rat == Rat.LTE && it.channel == (cell.channel and 0xFFFF))
    }
}

/** Why a list of cells cannot be locked together. */
enum class LockProblem { EMPTY, LTE_NEEDS_PCI, WRONG_NUMBER, NR_NEEDS_BAND, NR_MIXED, TOO_MANY }

/**
 * The lists `celllock.c` hands to the modem and what it prints back. Only the modem's own commands for
 * 4G and 5G cells are used; it has none that are known for 2G and 3G.
 */
object CellLock {
    /** What newer modems take; older ones refuse more than 20. */
    const val MAX_LTE = 60
    const val MAX_NR_PCIS = 8

    private const val PCI = 0
    private const val CHANNEL = 1
    private const val NONE = 2
    private const val SEVERAL_PCIS = 3
    private const val BAND_BYTES = 64
    private val SCS = listOf(15, 30, 60, 120, 240)

    /** Bands with uplink and downlink on one frequency; their cells are nearly always 30 kHz apart. */
    private val TDD = setOf(34, 38, 39, 40, 41, 46, 47, 48, 50, 51, 53, 77, 78, 79, 90, 96, 101, 102, 104)

    /** The usual subcarrier spacing of a 5G band. */
    fun usualScs(band: Int?): Int = when {
        band == null -> 30
        band > 256 -> 120
        band in TDD -> 30
        else -> 15
    }

    fun problem(cells: List<LockCell>): LockProblem? {
        val (nr, lte) = cells.partition { it.rat == Rat.NR }
        return when {
            cells.isEmpty() -> LockProblem.EMPTY
            lte.any { it.pci == null } -> LockProblem.LTE_NEEDS_PCI
            lte.any { it.rat != Rat.LTE || it.channel !in 0..262_143 || it.pci!! !in 0..503 } -> LockProblem.WRONG_NUMBER
            nr.any { it.channel !in 1..3_279_165 || it.pci != null && it.pci !in 0..1007 || it.scsKhz !in SCS } -> LockProblem.WRONG_NUMBER
            nr.any { it.pci != null && it.band?.let { b -> b in 1..BAND_BYTES * 8 } != true } -> LockProblem.NR_NEEDS_BAND
            nr.any { it.pci == null } && nr.any { it.pci != null } -> LockProblem.NR_MIXED
            lte.size > MAX_LTE || nr.groupBy { it.channel }.any { it.value.size > MAX_NR_PCIS } -> LockProblem.TOO_MANY
            else -> null
        }
    }

    /** The two lists in hex, "-" for a technology that is not locked. */
    fun arguments(cells: List<LockCell>): Pair<String, String> {
        require(problem(cells) == null) { "${problem(cells)}" }
        val (nr, lte) = cells.distinct().partition { it.rat == Rat.NR }
        return lteList(lte) to nrList(nr)
    }

    private fun lteList(cells: List<LockCell>): String {
        if (cells.isEmpty()) return "-"
        val list = Bytes().u8(cells.size)
        for (c in cells) list.u16(c.pci!!).u32(c.channel)
        return Bytes().tlv(0x01, list).tlv(0x10, Bytes().u8(1)).hex() // 0x10: at once, without a restart
    }

    private fun nrList(cells: List<LockCell>): String {
        val one = cells.singleOrNull()
        val value = Bytes()
        val (type, id) = when {
            cells.isEmpty() -> return "-"
            cells.all { it.pci == null } -> {
                value.u8(cells.size)
                for (c in cells) value.u32(c.channel).u32(SCS.indexOf(c.scsKhz))
                CHANNEL to 0x11
            }
            one != null -> {
                value.u16(one.pci!!).u32(SCS.indexOf(one.scsKhz)).u32(one.channel).band(one.band!!)
                PCI to 0x10
            }
            else -> {
                val channels = cells.groupBy { Triple(it.channel, it.band!!, it.scsKhz) }
                value.u8(channels.size)
                for ((key, group) in channels) {
                    value.u8(group.size)
                    for (c in group) value.u16(c.pci!!)
                    // Here the spacing is a set of them, one bit each.
                    value.u16(1 shl SCS.indexOf(key.third)).u32(key.first).band(key.second)
                }
                SEVERAL_PCIS to 0x12
            }
        }
        return Bytes().tlv(0x01, Bytes().u32(type)).tlv(id, value).hex()
    }

    /** How a run of `celllock.c` ended. */
    enum class Result(val code: Int) { DONE(0), REFUSED(1), USAGE(2), LTE_IN_USE(3), NO_MODEM(4), NO_ANSWER(5) }

    fun result(code: Int): Result? = Result.entries.firstOrNull { it.code == code }

    /** What the modem is held to according to the last answers in [output]; null when it did not say. */
    fun parse(output: String): ModemLock? {
        var lte: List<LockCell>? = null
        var nr: List<LockCell>? = null
        var short = false
        for (line in output.lineSequence()) {
            val parts = line.trim().split(' ')
            if (parts.size < 3 || parts[1] != "0") continue
            val values = tlvs(parts.getOrNull(3).orEmpty()) ?: continue
            when (parts[0]) {
                "00d7" -> { lte = lteCells(values[0x10], long = false); short = true }
                "015a" -> { lte = lteCells(values[0x10], long = true); short = false }
                "010f" -> nr = nrCells(values)
            }
        }
        if (lte == null && nr == null) return null
        return ModemLock(lte.orEmpty() + nr.orEmpty(), short && !lte.isNullOrEmpty())
    }

    private fun lteCells(value: ByteBuffer?, long: Boolean): List<LockCell> = read {
        if (value == null) return emptyList()
        List(value.u8()) { val pci = value.u16(); LockCell(Rat.LTE, if (long) value.int else value.u16(), pci) }
    }

    private fun nrCells(values: Map<Int, ByteBuffer>): List<LockCell> = read {
        when (values[0x10]?.int) {
            PCI -> values[0x11]?.let { v ->
                val pci = v.u16(); val scs = SCS.getOrElse(v.int) { 15 }
                listOf(LockCell(Rat.NR, v.int, pci, v.band(), scs))
            }
            CHANNEL -> values[0x12]?.let { v -> List(v.u8()) { LockCell(Rat.NR, v.int, null, null, SCS.getOrElse(v.int) { 15 }) } }
            SEVERAL_PCIS -> values[0x13]?.let { v ->
                List(v.u8()) {
                    val pcis = List(v.u8()) { v.u16() }
                    val scs = SCS.getOrElse(Integer.numberOfTrailingZeros(v.u16())) { 15 }
                    val channel = v.int
                    val band = v.band()
                    pcis.map { LockCell(Rat.NR, channel, it, band, scs) }
                }.flatten()
            }
            else -> null
        }.orEmpty()
    }

    /** An answer cut short is read as no answer, never as half a list. */
    private inline fun read(cells: () -> List<LockCell>): List<LockCell> = try { cells() } catch (_: java.nio.BufferUnderflowException) { emptyList() }

    private fun tlvs(hex: String): Map<Int, ByteBuffer>? {
        if (hex.length % 2 != 0 || hex.any { it.digitToIntOrNull(16) == null }) return null
        val b = ByteBuffer.wrap(ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }).order(ByteOrder.LITTLE_ENDIAN)
        val out = HashMap<Int, ByteBuffer>()
        while (b.remaining() >= 3) {
            val id = b.u8()
            val size = b.u16()
            if (size > b.remaining()) return null
            val value = ByteArray(size).also(b::get)
            out[id] = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN)
        }
        return out
    }

    private fun ByteBuffer.u8() = get().toInt() and 0xFF
    private fun ByteBuffer.u16() = short.toInt() and 0xFFFF
    private fun ByteBuffer.band(): Int? {
        val mask = ByteArray(BAND_BYTES).also(::get)
        return (0 until BAND_BYTES * 8).firstOrNull { mask[it / 8].toInt() shr it % 8 and 1 == 1 }?.plus(1)
    }

    /** Little-endian bytes, as QMI has them. */
    private class Bytes {
        private val out = ByteArrayOutputStream()
        fun u8(v: Int) = apply { out.write(v) }
        fun u16(v: Int) = u8(v).u8(v shr 8)
        fun u32(v: Int) = u16(v).u16(v ushr 16)
        fun band(number: Int) = apply { out.write(ByteArray(BAND_BYTES).also { it[(number - 1) / 8] = (1 shl (number - 1) % 8).toByte() }) }
        fun tlv(id: Int, value: Bytes) = apply { val v = value.out.toByteArray(); u8(id).u16(v.size); out.write(v) }
        fun hex() = out.toByteArray().joinToString("") { "%02x".format(it) }
    }
}
