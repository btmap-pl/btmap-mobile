package pl.btmap.core.stations

import pl.btmap.core.location.Geo

/**
 * Chooses which station a neighbour cell belongs to. The modem reports only channel + PCI, which
 * repeat across the country, so several stations may fit. Nothing is ruled out by distance (LTE
 * can be heard from very far); the likeliest station is chosen and a doubtful choice is marked:
 *  - nearer stations are likelier;
 *  - a station several measured cells fit is likelier: the phone hears the sectors and bands of
 *    one mast together. Each such cell counts like halving the distance.
 */
object NeighbourPicker {
    /** A station that fits, [km] from the phone. */
    data class Candidate<T>(val lat: Double, val lng: Double, val km: Double, val value: T)
    data class Choice<T>(val candidate: Candidate<T>, val sure: Boolean)

    private const val SAME_SITE_M = 300
    private const val MAX_SUPPORT = 3

    /**
     * @param candidates of the cell, nearest first
     * @param others candidates of the other cells measured in the same network at the same time
     * @param serving places of the stations the phone is connected to
     * @param usualKm how far a cell of this band is usually heard
     */
    fun <T> pick(
        candidates: List<Candidate<T>>,
        others: List<List<Candidate<T>>>,
        serving: List<Pair<Double, Double>>,
        usualKm: Double,
    ): Choice<T>? {
        fun at(c: Candidate<T>, lat: Double, lng: Double) = Geo.distanceMeters(c.lat, c.lng, lat, lng) <= SAME_SITE_M
        fun support(c: Candidate<T>) = (others.count { list -> list.any { at(c, it.lat, it.lng) } } + serving.count { at(c, it.first, it.second) })
            .coerceAtMost(MAX_SUPPORT)

        val supports = candidates.map(::support)
        val best = candidates.indices.minByOrNull { candidates[it].km / (1 shl supports[it]) } ?: return null
        val chosen = candidates[best]
        // Another mast that fits almost as well makes it a guess.
        val rival = candidates.indices.filter { it != best && !at(chosen, candidates[it].lat, candidates[it].lng) }
            .minOfOrNull { candidates[it].km / (1 shl supports[it]) }
        val clear = rival == null || rival >= 2 * chosen.km / (1 shl supports[best])
        return Choice(chosen, sure = clear && (chosen.km <= usualKm || supports[best] >= 2))
    }
}
