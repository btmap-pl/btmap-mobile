package pl.btmap.core.diag

import pl.btmap.core.model.Band
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.Rat

/** What a carrier's downlink used during a measurement, as shares of the received data blocks. */
data class MimoCarrier(
    val rat: Rat,
    /** 0 = PCell, 1… = SCells in the modem's order; null when the modem does not say (5G). */
    val index: Int?,
    /** Received allocations the shares are made of. */
    val blocks: Int,
    /** MIMO layers → share (0–1). */
    val layers: Map<Int, Double>,
    /** Bits per symbol (2 = QPSK, 4, 6, 8 = 256QAM) → share (0–1). */
    val modulation: Map<Int, Double>,
    /** Average modulation and coding scheme (0–28) of the first transmissions; null when there were none. */
    val mcs: Double? = null,
) {
    val layersMax: Int get() = layers.keys.maxOrNull() ?: 0
    /** The number of layers used most of the time. */
    val layersMain: Int get() = layers.maxByOrNull { it.value }?.key ?: 0

    /**
     * The band of this carrier, from the data SIM's carriers [before] and [after] the measurement; null
     * when it is not certain: they changed meanwhile, or there are several SCells (the modem numbers
     * them in its own order).
     */
    fun bandIn(before: List<Carrier>, after: List<Carrier>): Band? {
        fun find(carriers: List<Carrier>): Band? {
            val same = carriers.filter { it.rat == rat }
            return when {
                rat != Rat.LTE -> same.singleOrNull()
                index == 0 -> same.singleOrNull { it.isPrimary }
                index == 1 && same.size == 2 -> same.singleOrNull { !it.isPrimary }
                else -> null
            }?.band
        }
        return find(before)?.takeIf { it == find(after) }
    }
}

/**
 * MIMO layers from a MediaTek modem recording. Feed it the unpacked blocks of [MtkModemLog]; it picks
 * the modem's PDSCH records (0x700D for LTE, 0x9009 for 5G) out of them. The field positions are those
 * MediaTek's own EngineerMode app uses for "LTE/NR Primary Cell MIMO Layers".
 *
 * Nothing is guessed: a record counts only when its header and length add up, and a carrier is
 * reported only when the modulation of its blocks agrees with their MCS in one of the 3GPP tables.
 */
class MtkMimo {

    private class Block(val layers: Int, val modulation: IntArray, val mcs: IntArray)

    private val blocks = LinkedHashMap<Pair<Rat, Int?>, MutableList<Block>>()
    private var tail = ByteArray(0)

    /** Records that were read, and those that did not add up. */
    var records = 0
        private set
    var rejected = 0
        private set

    fun feed(chunk: ByteArray) {
        val data = if (tail.isEmpty()) chunk else tail + chunk
        var keepFrom = maxOf(0, data.size - HEADER + 1)
        var at = 0
        while (at <= data.size - HEADER) {
            val id = recordId(data, at)
            if (id == 0) { at++; continue }
            val size = u16(data, at + 1)
            if (at + size > data.size) {
                // The rest of this record comes with the next chunk.
                keepFrom = at
                break
            }
            val ok = if (id == LTE_PDSCH) readLte(data, at + HEADER, at + size) else readNr(data, at + HEADER, at + size)
            if (ok) { records++; at += size } else { rejected++; at++ }
        }
        tail = data.copyOfRange(keepFrom, data.size)
    }

    fun carriers(): List<MimoCarrier> = blocks.mapNotNull { (key, list) ->
        if (list.size < MIN_BLOCKS || !modulationMatchesMcs(list)) return@mapNotNull null
        val streams = list.sumOf { it.modulation.size }.toDouble()
        MimoCarrier(
            rat = key.first,
            index = key.second,
            blocks = list.size,
            layers = list.groupingBy { it.layers }.eachCount().mapValues { it.value / list.size.toDouble() }.toSortedMap(),
            modulation = list.flatMap { it.modulation.asList() }.groupingBy { it }.eachCount().mapValues { it.value / streams }.toSortedMap(),
            // 28–31 mark retransmissions: they carry no scheme of their own (28 is one in the 64QAM table only).
            mcs = list.flatMap { it.mcs.asList() }.filter { it <= 27 }.takeIf { it.isNotEmpty() }?.average(),
        )
    }.sortedWith(compareBy({ it.rat != Rat.LTE }, { it.index ?: 0 }))

    /**
     * The record's id when a wanted one starts at [at], else 0. Header: type/version 0x11, size (24 bit),
     * two bytes, id, then the id and size + 10 once more.
     */
    private fun recordId(d: ByteArray, at: Int): Int {
        if (d[at].toInt() != 0x11 || d[at + 3].toInt() != 0) return 0
        val id = u16(d, at + 6)
        if (id != LTE_PDSCH && id != NR_PDSCH) return 0
        val size = u16(d, at + 1)
        val again = size + 10
        if (size <= HEADER || u8(d, at + 9) != again and 0xFF || u16(d, at + 10) != id + (again shr 8)) return 0
        return id
    }

    /** A list of allocations: 8 bytes each and 12 more per stream (codeword). */
    private fun readLte(d: ByteArray, from: Int, to: Int): Boolean {
        val version = u8(d, from)
        if (version !in 3..5 || to - from < 8) return false
        val count = u16(d, from + 4) or (u16(d, from + 6) shl 16)
        if (count !in 1..MAX_ALLOCATIONS) return false
        val read = ArrayList<Pair<Int, Block>>(count)
        var at = from + 8
        repeat(count) {
            if (at + 8 > to) return false
            val streams = bits(d, at, if (version == 5) 52 else 62, 2)
            val layers = bits(d, at, if (version == 5) 48 else 51, 3)
            val next = at + 8 + 12 * streams
            if (streams !in 1..2 || layers !in streams..4 || next > to) return false
            read += bits(d, at, 14, 3) to Block(
                layers,
                IntArray(streams) { MODULATION[bits(d, at, 132 + 96 * it, 2)] },
                IntArray(streams) { bits(d, at, 84 + 96 * it, 5) },
            )
            at = next
        }
        if (at != to) return false
        for ((carrier, block) in read) blocks.getOrPut(Rat.LTE to carrier) { ArrayList() } += block
        return true
    }

    /** One slot of 5G; layers are stored from 0. */
    private fun readNr(d: ByteArray, from: Int, to: Int): Boolean {
        val version = u8(d, from)
        if (version !in 1..9 || to - from < 34) return false
        if (bits(d, from, 160, 1) == 0) return true // no downlink in this slot
        val old = version <= 2
        blocks.getOrPut(Rat.NR to null) { ArrayList() } += Block(
            layers = bits(d, from, if (old) 254 else 222, 2) + 1,
            modulation = intArrayOf(MODULATION[bits(d, from, 200, 2)]),
            mcs = intArrayOf(bits(d, from, if (old) 256 else 236, 5)),
        )
        return true
    }

    private fun modulationMatchesMcs(list: List<Block>): Boolean {
        val streams = list.sumOf { it.mcs.size }
        return MCS_TABLES.any { table ->
            list.sumOf { b -> b.mcs.indices.count { table[b.mcs[it]] == b.modulation[it] } } >= streams * MIN_MATCH
        }
    }

    private fun u8(d: ByteArray, at: Int) = d[at].toInt() and 0xFF
    private fun u16(d: ByteArray, at: Int) = u8(d, at) or (u8(d, at + 1) shl 8)

    /** [count] bits from bit [bit] after byte [base], least significant first. */
    private fun bits(d: ByteArray, base: Int, bit: Int, count: Int): Int {
        var v = 0
        for (k in 0 until count) {
            val b = bit + k
            v = v or (((d[base + (b shr 3)].toInt() shr (b and 7)) and 1) shl k)
        }
        return v
    }

    private companion object {
        const val HEADER = 20
        const val LTE_PDSCH = 0x700D
        const val NR_PDSCH = 0x9009
        const val MAX_ALLOCATIONS = 2_000
        const val MIN_BLOCKS = 20
        const val MIN_MATCH = 0.9
        val MODULATION = intArrayOf(2, 4, 6, 8)

        private fun table(qpsk: Int, qam16: Int, qam64: Int, qam256: Int = 0, vararg reserved: Int) =
            IntArray(qpsk) { 2 } + IntArray(qam16) { 4 } + IntArray(qam64) { 6 } + IntArray(qam256) { 8 } + reserved

        /** Modulation by MCS index: 3GPP 36.213 table 7.1.7.1-1/1A = 38.214 table 5.1.3.1-1/2, and 5.1.3.1-3. */
        val MCS_TABLES = listOf(
            table(10, 7, 12, 0, 2, 4, 6),
            table(5, 6, 9, 8, 2, 4, 6, 8),
            table(15, 6, 8, 0, 2, 4, 6),
        )
    }
}
