package pl.btmap.core.telephony

import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.NetworkMode
import pl.btmap.core.model.Rat

/**
 * Which cell really serves the phone, and whether 5G is SA or NSA, decided by the technology the
 * phone is registered on for data (ServiceState), not by CellInfo alone.
 *
 * Xiaomi and other phones mark the NR leg of EN-DC (5G NSA) as a registered cell, now and then
 * without the LTE anchor at all. Taken at face value the app showed "PCell 1800 → 5G 2600" every
 * few seconds, logged the leg as a primary cell with the LTE bandwidth and called LTE "5G SA".
 */
object ServingRat {

    /**
     * Fixes the roles of [cells] for the data registration [dataRat]: under LTE a "registered" NR
     * cell is the NSA leg (secondary); under NR (SA) a "registered" LTE cell is only measured
     * (neighbour). When the list has only the "registered" NR leg and no LTE anchor, which happens
     * for a few seconds at a time, [lastAnchor] (the LTE PCell seen just before) stands in for it.
     * Left as reported when [dataRat] is unknown or no cell of it is available.
     */
    fun correct(cells: List<Cell>, dataRat: Rat?, lastAnchor: Cell? = null): List<Cell> {
        if (dataRat != Rat.LTE && dataRat != Rat.NR) return cells
        var list = cells
        if (list.none { it.role == CellRole.PRIMARY && it.rat == dataRat }) {
            val stray = list.any { it.role == CellRole.PRIMARY && it.rat != dataRat }
            if (!stray || lastAnchor == null || lastAnchor.rat != dataRat) return cells
            list = listOf(lastAnchor.copy(role = CellRole.PRIMARY)) + list.filterNot { it.key == lastAnchor.key }
        }
        return list.map { c ->
            when {
                c.role != CellRole.PRIMARY || c.rat == dataRat -> c
                c.rat == Rat.NR -> c.copy(role = CellRole.SECONDARY)
                c.rat == Rat.LTE -> c.copy(role = CellRole.NEIGHBOUR)
                else -> c
            }
        }
    }

    /**
     * The network mode. [dataRat] NR is 5G SA whatever the display override says; under LTE an NR
     * override means NSA. Without [dataRat] the primary cell decides, as before.
     */
    fun mode(
        primaryRat: Rat?,
        dataRat: Rat?,
        overrideNsa: Boolean,
        overrideAdvanced: Boolean,
        overrideLteCa: Boolean,
        bandwidthCount: Int,
    ): NetworkMode {
        if (dataRat == Rat.NR) return NetworkMode.NR_SA
        val rat = dataRat ?: primaryRat
        val anchored = rat == Rat.LTE || rat == null || (rat == Rat.NR && dataRat == null)
        if (overrideNsa && anchored) return NetworkMode.NR_NSA
        if (overrideAdvanced && anchored) return if (rat == Rat.NR) NetworkMode.NR_SA else NetworkMode.NR_NSA_MMWAVE
        return when (rat) {
            Rat.NR -> NetworkMode.NR_SA
            Rat.LTE -> if (bandwidthCount > 1 || overrideLteCa) NetworkMode.LTE_CA else NetworkMode.LTE
            Rat.WCDMA -> NetworkMode.UMTS
            Rat.GSM -> NetworkMode.GSM
            null -> NetworkMode.NONE
        }
    }
}
