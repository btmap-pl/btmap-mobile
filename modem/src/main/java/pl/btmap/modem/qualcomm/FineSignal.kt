package pl.btmap.modem.qualcomm

import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.Rat
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Signal of one cell in tenths of a dBm or dB, as the modem measures it; Android rounds these to whole ones. */
data class FineSignal(
    val rat: Rat,
    /** Null when the modem gives the figures of the 5G cell in use without saying which it is. */
    val pci: Int?,
    /** The NR-ARFCN, or the last 16 bits of the EARFCN: the modem gives no more here. */
    val channel: Int?,
    val rsrp: Int? = null,
    val rsrq: Int? = null,
    val rssi: Int? = null,
    val sinr: Int? = null,
) {
    /** The same PCI is used again on other channels, so without one only the cell the phone is on is certain. */
    fun isOf(cell: Cell): Boolean {
        if (cell.rat != rat || pci == null || pci != cell.identity.physicalId) return false
        val other = cell.identity.channel?.let { if (rat == Rat.LTE) it and 0xFFFF else it }
        return if (channel == null || other == null) cell.isServing && (rat == Rat.NR || cell.role == CellRole.PRIMARY) else channel == other
    }
}

/** The reading of [cell], one of the SIM's [cells]; null when none is certainly its own. */
fun List<FineSignal>.of(cell: Cell, cells: List<Cell>): FineSignal? =
    firstOrNull { it.isOf(cell) }
        ?: firstOrNull { it.rat == cell.rat && it.pci == null }?.takeIf { cell.isServing && cells.count { c -> c.rat == cell.rat && c.isServing } == 1 }

/**
 * Reads what `cellmeter.c` prints: for every reading the answers to "where is the phone" (0043) and "how
 * strong is the signal" (004f).
 */
class FineSignalReader {
    private var cells: List<FineSignal> = emptyList()
    private var servingLte: Int? = null
    private var servingChannel: Int? = null

    /** Takes one line; returns the cells of a reading once it is whole, null in between. */
    fun line(text: String): List<FineSignal>? {
        val parts = text.trim().split(' ')
        if (parts.size < 3) return null
        val values = if (parts[1] == "0") tlvs(parts.getOrNull(3).orEmpty()).orEmpty() else emptyMap()
        return when (parts[0]) {
            "0043" -> { place(values); null }
            "004f" -> withSignal(values)
            else -> null
        }
    }

    private fun place(values: Map<Int, ByteBuffer>) {
        val found = ArrayList<FineSignal>()
        servingLte = null
        servingChannel = null
        // 4G: the cells on the channel of the serving one, itself among them.
        read(values[0x13]) { v ->
            v.position(1 + 3 + 2 + 4)
            val channel = v.u16()
            servingLte = v.u16()
            servingChannel = channel
            v.position(v.position() + 4)
            repeat(v.u8()) { found += lte(v, channel) }
        }
        // 4G: other channels.
        read(values[0x14]) { v ->
            v.position(1)
            repeat(v.u8()) {
                val channel = v.u16()
                v.position(v.position() + 3)
                repeat(v.u8()) { found += lte(v, channel) }
            }
        }
        read(values[0x2F]) { v ->
            v.position(3 + 3 + 8)
            val pci = v.u16()
            val rsrq = v.short.toInt(); val rsrp = v.short.toInt(); val sinr = v.short.toInt()
            found += FineSignal(Rat.NR, pci, values[0x2E]?.takeIf { it.remaining() >= 4 }?.int, rsrp.rsrp(), rsrq.rsrq(), null, sinr.sinr())
        }
        cells = found.filter { it.rsrp != null || it.rsrq != null || it.sinr != null }
    }

    private fun withSignal(values: Map<Int, ByteBuffer>): List<FineSignal> {
        var all = cells
        read(values[0x14]) { v ->
            v.position(4)
            val sinr = v.short.toInt().sinr()
            val pci = servingLte
            if (sinr != null && pci != null) {
                val at = all.indexOfFirst { it.rat == Rat.LTE && it.pci == pci && it.channel == servingChannel }
                all = if (at >= 0) all.mapIndexed { i, c -> if (i == at) c.copy(sinr = sinr) else c } else all + FineSignal(Rat.LTE, pci, servingChannel, sinr = sinr)
            }
        }
        read(values[0x17]) { v ->
            v.position(2)
            val sinr = v.short.toInt().sinr()
            // Beside 4G some modems do not say which 5G cell it is; its power comes in whole dBm then, which Android has too.
            if (sinr != null && all.none { it.rat == Rat.NR }) all = all + FineSignal(Rat.NR, null, null, sinr = sinr)
        }
        return all
    }

    private fun lte(v: ByteBuffer, channel: Int): FineSignal {
        val pci = v.u16()
        val rsrq = v.short.toInt(); val rsrp = v.short.toInt(); val rssi = v.short.toInt()
        v.short // selection level
        return FineSignal(Rat.LTE, pci, channel, rsrp.rsrp(), rsrq.rsrq(), rssi.takeIf { it in -1_300..-1 })
    }

    // -32768 stands for "not measured"; anything else out of the possible range is no measurement either.
    private fun Int.rsrp() = takeIf { it in -1_560..-300 }
    private fun Int.rsrq() = takeIf { it in -430..200 }
    private fun Int.sinr() = takeIf { it in -300..500 }

    /** An answer cut short adds nothing more. */
    private inline fun read(value: ByteBuffer?, body: (ByteBuffer) -> Unit) {
        if (value == null) return
        try { body(value) } catch (_: BufferUnderflowException) {} catch (_: IllegalArgumentException) {}
    }

    private fun ByteBuffer.u8() = get().toInt() and 0xFF
    private fun ByteBuffer.u16() = short.toInt() and 0xFFFF
}

/** The values of a QMI answer in hex by their number; null when it is no such answer. */
internal fun tlvs(hex: String): Map<Int, ByteBuffer>? {
    if (hex.length % 2 != 0 || hex.any { it.digitToIntOrNull(16) == null }) return null
    val b = ByteBuffer.wrap(ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }).order(ByteOrder.LITTLE_ENDIAN)
    val out = HashMap<Int, ByteBuffer>()
    while (b.remaining() >= 3) {
        val id = b.get().toInt() and 0xFF
        val size = b.short.toInt() and 0xFFFF
        if (size > b.remaining()) return null
        val value = ByteArray(size).also(b::get)
        out[id] = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN)
    }
    return out
}
