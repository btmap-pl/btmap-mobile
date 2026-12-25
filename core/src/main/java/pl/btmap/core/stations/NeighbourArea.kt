package pl.btmap.core.stations

import pl.btmap.core.location.Geo
import pl.btmap.core.model.CellIdentity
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
 *  - the PCI the phone itself had while served by that cell;
 *  - its own PCI, when the database has it (another PCI all but rules the cell out);
 *  - the PCI of the same sector on another band (Play), or of the next sector on the same band;
 *  - for the shared N! network, the PCI of the partner's cell on the same mast: T-Mobile and
 *    Orange use eNB 1xxxxx and 2xxxxx with the same last five digits, and the same sector is
 *    numbered 5 apart (71 and 76).
 * The figures come from the BTSearch database of December 2026. With PCIs hidden as often as they
 * are missing there, the right eNB is found in 80–84% of cases (44–60% by PCI alone), and in 98%
 * of those with a confidence of [SURE] or more.
 *
 * A cell reaches as far as the network is sparse: in Warsaw 95% of the cells handed over to were
 * nearer than the sixth nearest eNB of the channel is, or little further (2.6 km), while in the
 * country they are up to 9 km away. With this, on 1055 real handovers in Warsaw the match was
 * [SURE] in 89% of cases and always right (51% when only the band's range was used).
 *
 * The database has a 5G PCI for only a fifth of the stations of Plus, Orange and T-Mobile, so the
 * station with the measured PCI is often another one, further away. Simulated in Warsaw with that
 * share missing, matches below 90% were wrong more often than right, and 94% of those above were
 * right. Other 5G cells are therefore left without a station, except on the mast of the LTE anchor.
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

    /**
     * The likeliest cell; null when nothing around transmits on the channel. [anchor] is the station
     * of the LTE cell when the cell looked for is its 5G leg. [served]: the cells the phone was once
     * served by with this channel and PCI.
     */
    fun find(
        mnc: Int, rat: Rat, channel: Int, pci: Int, lat: Double, lng: Double, anchor: DbSite? = null, served: List<CellIdentity> = emptyList(),
    ): Match? {
        val mhz = if (rat == Rat.NR) Bands.nr(channel)?.downlinkMhz?.toInt() else null
        val candidates = byChannel[Triple(mnc, rat, channel)].orEmpty() +
            (mhz?.let { m -> withoutChannel[mnc to rat]?.filter { sameBand(it.band!!, m) } }.orEmpty())
        val placed = candidates.map { it to Geo.distanceMeters(lat, lng, it.site.lat, it.site.lng) / 1000.0 }
        val range = CellRange.maxKm(rat, channel) / 2.5
        val sixth = placed.sortedBy { it.second }.distinctBy { group(it.first) }.getOrNull(5)?.second
        val reach = if (sixth == null) range else minOf(range, maxOf(if (rat == Rat.NR) 1.2 * sixth else sixth, MIN_REACH_KM))
        fun onAnchor(c: AreaCell) = anchor != null && Geo.distanceMeters(anchor.lat, anchor.lng, c.site.lat, c.site.lng) < 150
        val best = HashMap<Any, Pair<AreaCell, Double>>()
        for ((c, km) in placed) {
            // LTE is sometimes heard from very far; 5G from another town is always a wrong match.
            if (rat == Rat.NR && km > 2 * CellRange.maxKm(rat, channel)) continue
            val weight = (if (wasServing(c, served)) 1.0 else likelihood(c, pci)) / (1 + (km / reach).pow(5)) * (if (onAnchor(c)) SAME_MAST else 1.0)
            val key = group(c)
            if (weight > (best[key]?.second ?: -1.0)) best[key] = c to weight
        }
        val total = best.values.sumOf { it.second }
        val (cell, weight) = best.values.maxByOrNull { it.second } ?: return null
        val km = Geo.distanceMeters(lat, lng, cell.site.lat, cell.site.lng) / 1000.0
        val confidence = when {
            total <= 0 || (cell.pci != null && cell.pci != pci && !wasServing(cell, served)) -> 0.0
            // The only fit, but further than such a cell is usually heard.
            km > 2 * CellRange.maxKm(rat, channel) -> minOf(weight / total, FAR)
            else -> weight / total
        }
        if (rat == Rat.NR && confidence < SURE_NR && !onAnchor(cell)) return Match(cell, minOf(confidence, UNNAMED))
        return Match(cell, confidence)
    }

    private fun wasServing(c: AreaCell, served: List<CellIdentity>) =
        c.node != null && served.any { it.rat == c.rat && it.nodeId == c.node && it.localCellId?.toLong() == c.cid }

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
                if (known == pci && sameSector(o, c)) p = maxOf(p, repeatsOnOtherBand(c))
            } else if (o.cid != null && c.cid != null && abs(o.cid - c.cid) <= 2) {
                p = maxOf(p, nextSector(c, (c.cid - o.cid).toInt(), pci - known))
            }
        }
        if (c.rat == Rat.NR) {
            // The sectors of a 5G station mostly have consecutive PCIs; some are missing in the database.
            val listed = byGroup[group(c)].orEmpty().filter { it.pci != null && sameBand(mhz(it), mhz(c)) }.mapTo(HashSet()) { it.pci!! }
            if (listed.size in 1..2 && listed.any { abs(it - pci) <= 2 }) p = maxOf(p, 0.15)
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
        if (c.rat == Rat.NR && lteOfSite[c.mnc to c.siteId].orEmpty().any { it.pci == pci }) p = maxOf(p, repeatsLte(c))
        return p
    }

    /**
     * How often a sector has the same PCI on another band, by BTSearch: in Poland only Play plans its
     * PCIs so; Plus does in 70 of 3880 pairs, Orange and T-Mobile in 2–5%.
     */
    private fun repeatsOnOtherBand(c: AreaCell) = when {
        mcc != POLAND -> 0.5
        c.mnc == PLAY -> 0.72
        else -> 0.04
    }

    /**
     * How often the PCI changes by [pciStep] when the cell number does by [cidStep] on one band. N!
     * counts both up together; Plus does too, or numbers the sectors the other way round.
     */
    private fun nextSector(c: AreaCell, cidStep: Int, pciStep: Int): Double = when {
        mcc != POLAND -> if (pciStep == cidStep) 0.6 else 0.0
        c.mnc == PLAY -> 0.0
        c.mnc in NETWORKS -> if (pciStep == cidStep) 0.9 else 0.0
        else -> if (pciStep == cidStep) 0.5 else if (pciStep == -cidStep) 0.3 else 0.0
    }

    /**
     * How often a 5G cell repeats a PCI of its station's LTE cells, by BTSearch: Play 7348 of 7403,
     * Orange on 2100 628 of 717, on 3500 7% and on 700 4%; T-Mobile (a part of its cells) on 2100
     * all 66 and on 3500 7 of 61. With this, Orange's 5G station is right in 84% of simulated
     * measurements on 700, 98% on 2100 and 87% on 3500, Play's in 98%.
     */
    private fun repeatsLte(c: AreaCell): Double {
        val mhz = mhz(c)
        return when {
            c.mnc == PLAY -> 0.85
            c.mnc == T_MOBILE && mhz in 2_000..2_200 -> 0.85
            c.mnc == ORANGE && mhz in 2_000..2_200 -> 0.8
            c.mnc in NETWORKS && mhz > 3_000 -> 0.08
            c.mnc in NETWORKS -> 0.04
            else -> 0.02
        }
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

    private fun mhz(c: AreaCell): Int = c.band ?: Bands.nr(c.channel)?.downlinkMhz?.toInt() ?: 0

    private fun sameBand(a: Int, b: Int) = if (a in 3_300..3_800) b in 3_300..3_800 else abs(a - b) <= 100

    companion object {
        /** From this confidence on a match is shown without a remark. */
        const val SURE = 0.8
        /** Below [SURE] but likelier than all others together. */
        const val LIKELY = 0.5
        /** 5G needs more, and is not named below it. */
        private const val SURE_NR = 0.9
        private const val UNNAMED = 0.4

        /** A cell listed with another PCI: only if nothing else fits, as the database may be out of date. */
        private const val CHANGED = 0.00001
        private const val FAR = 0.6
        private const val MIN_REACH_KM = 0.7
        private const val POLAND = 260
        private const val PLAY = 6
        /** T-Mobile and Orange: the shared N! network. */
        private const val T_MOBILE = 2
        private const val ORANGE = 3
        private val NETWORKS = setOf(T_MOBILE, ORANGE)
        /** How much likelier the mast of the LTE anchor is for its 5G leg than another at that distance. */
        private const val SAME_MAST = 8.0

        /** Operators whose cells help to recognise those of [mnc]. */
        fun helpers(mcc: Int, mnc: Int): Set<Int> = if (mcc == POLAND && mnc in NETWORKS) NETWORKS else setOf(mnc)
    }
}
