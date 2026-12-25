package pl.btmap.core.stations

import pl.btmap.core.location.Geo
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Bands
import pl.btmap.core.radio.CellRange
import kotlin.math.abs
import kotlin.math.pow

/** A cell of the station database near the phone. [band] is its frequency in MHz when the channel is not known. */
data class AreaCell(
    val mnc: Int, val rat: Rat, val node: Long?, val cid: Long?, val area: Int?, val pci: Int?, val channel: Int?, val band: Int?,
    val site: DbSite, val siteId: Long,
)

/**
 * Finds which cell a neighbour is. The modem gives only its channel and PCI, and the database has
 * the PCI of about half of the cells, so looking the PCI up mostly finds a wrong station far away
 * or none. Every eNB around that transmits on the channel is therefore weighed: how likely it is
 * to be heard at its distance, times how well the PCI fits what is known about that eNB:
 *  - its own PCI, when the database has it (another PCI all but rules the cell out);
 *  - the PCI of the same sector on another band, or of the next sector on the same band;
 *  - for the shared N! network, the PCI of the partner's cell on the same mast: T-Mobile and
 *    Orange use eNB 1xxxxx and 2xxxxx with the same last five digits, and the same sector is
 *    numbered 5 apart (71 and 76).
 * The figures come from the BTSearch database of December 2026. With PCIs hidden as often as they
 * are missing there, the right eNB is found in 80–84% of cases (44–60% by PCI alone), and in 98%
 * of those with a confidence of [SURE] or more.
 */
class NeighbourArea(cells: List<AreaCell>, private val mcc: Int) {
    /** [confidence] is the share of this eNB among all that could be the neighbour, 0..1. */
    data class Match(val cell: AreaCell, val confidence: Double)

    private val byChannel = cells.filter { it.channel != null }.groupBy { Triple(it.mnc, it.rat, it.channel!!) }
    private val withoutChannel = cells.filter { it.channel == null && it.band != null }.groupBy { it.mnc to it.rat }
    private val byGroup = cells.groupBy(::group)
    private val lteOfSite = cells.filter { it.rat == Rat.LTE && it.pci != null }.groupBy { it.mnc to it.siteId }
    private val shared = if (mcc != POLAND) emptyMap() else cells
        .filter { it.mnc in NETWORKS && it.rat == Rat.LTE && it.node != null && it.cid != null && it.pci != null }
        .groupBy { Triple(it.mnc, it.node!! % 100_000, it.cid!! % 5) }

    /** The likeliest cell; null when nothing around transmits on the channel. */
    fun find(mnc: Int, rat: Rat, channel: Int, pci: Int, lat: Double, lng: Double): Match? {
        val mhz = if (rat == Rat.NR) Bands.nr(channel)?.downlinkMhz?.toInt() else null
        val candidates = byChannel[Triple(mnc, rat, channel)].orEmpty() +
            (mhz?.let { m -> withoutChannel[mnc to rat]?.filter { sameBand(it.band!!, m) } }.orEmpty())
        val reach = CellRange.maxKm(rat, channel) / 2.5
        val best = HashMap<Any, Pair<AreaCell, Double>>()
        for (c in candidates) {
            val km = Geo.distanceMeters(lat, lng, c.site.lat, c.site.lng) / 1000.0
            // LTE is sometimes heard from very far; 5G from another town is always a wrong match.
            if (rat == Rat.NR && km > 2 * CellRange.maxKm(rat, channel)) continue
            val weight = likelihood(c, pci) / (1 + (km / reach).pow(3.5))
            val key = group(c)
            if (weight > (best[key]?.second ?: -1.0)) best[key] = c to weight
        }
        val total = best.values.sumOf { it.second }
        val (cell, weight) = best.values.maxByOrNull { it.second } ?: return null
        val km = Geo.distanceMeters(lat, lng, cell.site.lat, cell.site.lng) / 1000.0
        val confidence = when {
            total <= 0 || (cell.pci != null && cell.pci != pci) -> 0.0
            // The only fit, but further than such a cell is usually heard.
            km > 2 * CellRange.maxKm(rat, channel) -> minOf(weight / total, FAR)
            else -> weight / total
        }
        return Match(cell, confidence)
    }

    /** One eNB; 5G cells have no gNB number in the database, so there it is the site. */
    private fun group(c: AreaCell): Any = Triple(c.mnc, c.rat, c.node ?: -c.siteId)

    /** How well [pci] fits the cell, 0..1. */
    private fun likelihood(c: AreaCell, pci: Int): Double {
        if (c.pci != null) return if (c.pci == pci) 1.0 else CHANGED
        var p = if (c.rat == Rat.NR) 1 / 1008.0 else 1 / 504.0
        for (o in byGroup[group(c)].orEmpty()) {
            val known = o.pci ?: continue
            if (o === c) continue
            if (o.channel != c.channel) {
                if (known == pci && sameSector(o, c)) p = maxOf(p, if (c.mnc == PLAY && mcc == POLAND) 0.72 else 0.5)
            } else if (o.cid != null && c.cid != null && abs(o.cid - c.cid) <= 2 && pci - known == (c.cid - o.cid).toInt() && !(c.mnc == PLAY && mcc == POLAND)) {
                p = maxOf(p, 0.6)
            }
        }
        if (mcc != POLAND) return p
        if (c.rat == Rat.LTE && c.mnc in NETWORKS && c.node != null && c.cid != null) {
            val band = Bands.lte(c.channel)?.number
            val partner = NETWORKS.first { it != c.mnc }
            val same = shared[Triple(partner, c.node % 100_000, c.cid % 5)].orEmpty().any {
                it.pci == pci && Bands.lte(it.channel)?.number == band && Geo.distanceMeters(it.site.lat, it.site.lng, c.site.lat, c.site.lng) < 1_000
            }
            if (same) p = maxOf(p, 0.8)
        }
        // The 5G cell repeats a PCI of the station's LTE cells: always at Play, sometimes at N!.
        if (c.rat == Rat.NR && lteOfSite[c.mnc to c.siteId].orEmpty().any { it.pci == pci }) {
            p = maxOf(p, when (c.mnc) { PLAY -> 0.85; in NETWORKS -> 0.2; else -> 0.03 })
        }
        return p
    }

    /** Whether two cells of an eNB point the same way, by how each network numbers its cells. */
    private fun sameSector(a: AreaCell, b: AreaCell): Boolean {
        val x = a.cid ?: return true
        val y = b.cid ?: return true
        if (mcc != POLAND) return true
        return when (a.mnc) {
            in NETWORKS -> x % 5 == y % 5
            PLAY -> x / 10 == y / 10
            else -> x % 10 == y % 10
        }
    }

    private fun sameBand(a: Int, b: Int) = if (a in 3_300..3_800) b in 3_300..3_800 else abs(a - b) <= 100

    companion object {
        /** From this confidence on a match is shown without a remark. */
        const val SURE = 0.8
        /** Below [SURE] but likelier than all others together. */
        const val LIKELY = 0.5

        /** A cell listed with another PCI: only if nothing else fits, as the database may be out of date. */
        private const val CHANGED = 0.00001
        private const val FAR = 0.6
        private const val POLAND = 260
        private const val PLAY = 6
        /** T-Mobile and Orange: the shared N! network. */
        private val NETWORKS = setOf(2, 3)

        /** Operators whose cells help to recognise those of [mnc]. */
        fun helpers(mcc: Int, mnc: Int): Set<Int> = if (mcc == POLAND && mnc in NETWORKS) NETWORKS else setOf(mnc)
    }
}
