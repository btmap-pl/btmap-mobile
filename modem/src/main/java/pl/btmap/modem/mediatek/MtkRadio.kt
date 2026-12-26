package pl.btmap.modem.mediatek

import pl.btmap.core.model.Rat
import pl.btmap.modem.LinkUse
import pl.btmap.modem.ModemCell

/**
 * What a MediaTek modem recording says about the radio link: MIMO layers, modulation and damaged blocks
 * of every carrier, which cell each carrier is, and the neighbours the modem measures. Feed it the
 * unpacked blocks of [MtkLogFile].
 *
 * The positions of the fields are those MediaTek's own EngineerMode app uses, or were read from
 * recordings of a POCO X6 Pro and compared with what Android reported at that moment. Nothing is guessed:
 * a record counts only when its length adds up, and a carrier is reported only when the modulation of
 * its blocks agrees with their MCS in one of the 3GPP tables.
 */
class MtkRadio {

    /** One allocation: an entry per stream (codeword) in the arrays. */
    private class Block(val layers: Int, val modulation: IntArray, val mcs: IntArray, val received: BooleanArray?)
    private class Grant(val modulation: Int, val mcs: Int)
    private data class Key(val slot: Int?, val rat: Rat, val index: Int?)

    private val down = LinkedHashMap<Key, MutableList<Block>>()
    private val up = HashMap<Key, MutableList<Grant>>()
    /** Every cell a carrier was during the recording: channel to PCI. */
    private val serving = HashMap<Key, MutableSet<Pair<Int, Int>>>()
    private val measured = LinkedHashMap<Triple<Int?, Int, Int>, ModemCell>()

    private val trace = MtkTrace(setOf(LTE_PDSCH, NR_PDSCH, LTE_SERVING, LTE_NEIGHBOURS, LTE_PUSCH)) {
        when (it.id) {
            LTE_PDSCH -> readLte(it)
            NR_PDSCH -> readNr(it)
            LTE_SERVING -> readServing(it)
            LTE_NEIGHBOURS -> readNeighbours(it)
            else -> readUplink(it)
        }
    }

    val records: Int get() = trace.records
    val rejected: Int get() = trace.rejected

    fun feed(chunk: ByteArray) = trace.feed(chunk)

    /** Cells of both SIMs, each as measured last. */
    fun cells(): List<ModemCell> = measured.values.toList()

    /** Carriers of the SIM in [slot], or of the only one there is when the modem does not name the SIM. */
    fun carriers(slot: Int = 0): List<LinkUse> {
        val named = down.keys.any { it.slot != null }
        return down.filterKeys { if (named) it.slot == slot else true }.mapNotNull { (key, list) ->
            if (list.size < MIN_BLOCKS || !agrees(list.flatMap { b -> b.mcs.indices.map { b.mcs[it] to b.modulation[it] } }, MCS_TABLES)) return@mapNotNull null
            val streams = list.flatMap { it.modulation.asList() }
            val first = list.flatMap { it.mcs.asList() }.filter { it <= LAST_MCS }
            val received = list.flatMap { it.received?.asList().orEmpty() }
            val sent = up[key].orEmpty()
            val cell = serving[key]?.singleOrNull()
            LinkUse(
                rat = key.rat,
                index = key.index,
                blocks = list.size,
                layers = shares(list.map { it.layers }),
                modulation = shares(streams),
                mcs = first.takeIf { it.isNotEmpty() }?.average(),
                errors = received.takeIf { it.size >= MIN_FOR_ERRORS }?.let { r -> r.count { !it } / r.size.toDouble() },
                uplinkModulation = if (sent.size >= MIN_BLOCKS && agrees(sent.map { it.mcs to it.modulation }, UPLINK_TABLES)) shares(sent.map { it.modulation }) else emptyMap(),
                channel = cell?.first,
                physicalId = cell?.second,
            )
        }.sortedWith(compareBy({ it.rat != Rat.LTE }, { it.index ?: 0 }))
    }

    /** A list of allocations: 8 bytes each and 12 more per stream. */
    private fun readLte(r: MtkRecord): Boolean {
        if (r.size < 8 || r.version !in 3..5) return false
        val count = r.int(4)
        if (count !in 1..MAX_ALLOCATIONS) return false
        val read = ArrayList<Pair<Int, Block>>(count)
        var at = 8
        repeat(count) {
            if (at + 8 > r.size) return false
            val streams = r.bits(at, if (r.version == 5) 52 else 62, 2)
            val layers = r.bits(at, if (r.version == 5) 48 else 51, 3)
            val next = at + 8 + 12 * streams
            if (streams !in 1..2 || layers !in streams..4 || next > r.size) return false
            read += r.bits(at, 14, 3) to Block(
                layers,
                IntArray(streams) { MODULATION[r.bits(at, 132 + 96 * it, 2)] },
                IntArray(streams) { r.bits(at, 84 + 96 * it, 5) },
                BooleanArray(streams) { r.bits(at, 64 + 96 * it, 1) == 1 },
            )
            at = next
        }
        if (at != r.size) return false
        for ((carrier, block) in read) down.getOrPut(Key(r.slot, Rat.LTE, carrier)) { ArrayList() } += block
        return true
    }

    /** One slot of 5G; layers are stored from 0. */
    private fun readNr(r: MtkRecord): Boolean {
        if (r.size < 34 || r.version !in 1..9) return false
        if (r.bits(0, 160, 1) == 0) return true // no downlink in this slot
        val old = r.version <= 2
        down.getOrPut(Key(r.slot, Rat.NR, null)) { ArrayList() } += Block(
            layers = r.bits(0, if (old) 254 else 222, 2) + 1,
            modulation = intArrayOf(MODULATION[r.bits(0, 200, 2)]),
            mcs = intArrayOf(r.bits(0, if (old) 256 else 236, 5)),
            received = null,
        )
        return true
    }

    /** What the phone was allowed to send: 28 bytes per grant. */
    private fun readUplink(r: MtkRecord): Boolean {
        if (r.size < 4 || r.version != 1) return false
        val count = r.byte(1)
        if (count == 0 || r.size != 4 + 28 * count) return false
        for (i in 0 until count) {
            val at = 4 + 28 * i
            if (r.bits(at, 32, 1) == 0) continue
            val mcs = r.bits(at, 33, 5)
            // 29–31 only ask to repeat a block and name no modulation.
            if (mcs <= 28) up.getOrPut(Key(r.slot, Rat.LTE, r.bits(at, 17, 3))) { ArrayList() } += Grant(MODULATION[r.bits(at, 54, 2)], mcs)
        }
        return true
    }

    /** The cell of one carrier, and from version 4 on its measurements, 32 bytes each. */
    private fun readServing(r: MtkRecord): Boolean {
        if (r.size < 8 || r.version !in 1..4) return false
        val pci = r.bits(0, 8, 9)
        val index = r.bits(0, 17, 3)
        val channel = r.bits(0, 32, if (r.version <= 2) 16 else 17)
        val count = r.bits(0, 59, 5)
        if (pci > MAX_PCI || r.version == 4 && r.size != 8 + 32 * count) return false
        serving.getOrPut(Key(r.slot, Rat.LTE, index)) { HashSet() } += channel to pci
        if (r.version == 4 && count > 0) {
            val at = 8 + 32 * (count - 1)
            add(r.slot, channel, pci, r.signedShort(at + 4), r.signedByte(at + 10), r.signedByte(at + 20), index)
        }
        return true
    }

    /** Neighbours on one channel: groups of up to seven cells, 24 bytes per cell. */
    private fun readNeighbours(r: MtkRecord): Boolean {
        if (r.size < 8 || r.version != 3) return false
        val channel = r.bits(0, 8, 17)
        val found = ArrayList<Int>()
        var at = 8
        repeat(r.byte(4) and 31) {
            if (at + 4 > r.size) return false
            val count = r.byte(at) and 7
            at += 4
            repeat(count) {
                if (at + 24 > r.size) return false
                found += at
                at += 24
            }
        }
        if (at != r.size || found.any { r.bits(it, 0, 9) > MAX_PCI }) return false
        found.forEach { add(r.slot, channel, r.bits(it, 0, 9), r.signedShort(it + 4), r.signedByte(it + 10), r.signedByte(it + 21), null) }
        return true
    }

    /**
     * Values outside of what 3GPP lets a phone report mark an antenna or a cell without a measurement;
     * a SINR of 40 dB is what the modem writes before it has measured it.
     */
    private fun add(slot: Int?, channel: Int, pci: Int, rsrp: Int, rsrq: Int, sinr: Int, carrier: Int?) {
        if (rsrp !in -140..-44) return
        val key = Triple(slot, channel, pci)
        val last = measured[key]
        measured[key] = ModemCell(
            slot, channel, pci, rsrp,
            rsrq = rsrq.takeIf { it in -34..3 } ?: last?.rsrq,
            sinr = sinr.takeIf { it in -23..39 } ?: last?.sinr,
            carrier = carrier ?: last?.carrier,
        )
    }

    private companion object {
        const val LTE_SERVING = 0x7001
        const val LTE_NEIGHBOURS = 0x7002
        const val LTE_PUSCH = 0x700A
        const val LTE_PDSCH = 0x700D
        const val NR_PDSCH = 0x9009
        const val MAX_ALLOCATIONS = 2_000
        const val MAX_PCI = 503
        const val MIN_BLOCKS = 20
        const val MIN_MATCH = 0.9
        /** With fewer blocks a single damaged one would look like several percent. */
        const val MIN_FOR_ERRORS = 100
        /** 28–31 mark retransmissions: they carry no scheme of their own (28 is one in the 64QAM table only). */
        const val LAST_MCS = 27
        val MODULATION = intArrayOf(2, 4, 6, 8)

        fun shares(values: List<Int>): Map<Int, Double> =
            values.groupingBy { it }.eachCount().mapValues { it.value / values.size.toDouble() }.toSortedMap()

        fun agrees(blocks: List<Pair<Int, Int>>, tables: List<IntArray>): Boolean =
            tables.any { table -> blocks.count { (mcs, modulation) -> table[mcs] == modulation } >= blocks.size * MIN_MATCH }

        private fun table(qpsk: Int, qam16: Int, qam64: Int, qam256: Int = 0, vararg reserved: Int) =
            IntArray(qpsk) { 2 } + IntArray(qam16) { 4 } + IntArray(qam64) { 6 } + IntArray(qam256) { 8 } + reserved

        /** Modulation by MCS index: 3GPP 36.213 table 7.1.7.1-1/1A = 38.214 table 5.1.3.1-1/2, and 5.1.3.1-3. */
        val MCS_TABLES = listOf(
            table(10, 7, 12, 0, 2, 4, 6),
            table(5, 6, 9, 8, 2, 4, 6, 8),
            table(15, 6, 8, 0, 2, 4, 6),
        )
        /** The same for sending: 36.213 tables 8.6.1-1 and 8.6.1-3. */
        val UPLINK_TABLES = listOf(table(11, 10, 8), table(6, 8, 9, 6))
    }
}
