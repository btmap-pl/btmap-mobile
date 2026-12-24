package pl.btmap.core.radio

import pl.btmap.core.model.Band
import pl.btmap.core.model.Rat

/**
 * How far a cell can realistically be heard, by its frequency. Neighbours are reported only by
 * channel + PCI, and PCIs repeat every few kilometres of a dense network, so a match is accepted
 * only from a station the phone can actually hear: n78 from a city 30 km away is another cell
 * that happens to share the number.
 */
object CellRange {
    fun maxKm(downlinkMhz: Double?): Double = when {
        downlinkMhz == null -> 10.0
        downlinkMhz >= 3_000 -> 5.0
        downlinkMhz >= 2_200 -> 8.0
        downlinkMhz >= 1_300 -> 12.0
        else -> 20.0
    }

    fun maxKm(band: Band?): Double = maxKm(band?.downlinkMhz ?: band?.label?.toDoubleOrNull())

    fun maxKm(rat: Rat, channel: Int?): Double = maxKm(
        when (rat) {
            Rat.LTE -> Bands.lte(channel)
            Rat.NR -> Bands.nr(channel)
            Rat.WCDMA -> Bands.umts(channel)
            Rat.GSM -> Bands.gsm(channel)
        },
    )

    /**
     * Whether a match at [firstKm] can be trusted when the next station with the same channel and
     * PCI is at [secondKm]: with both at a similar distance it cannot be told which one is heard.
     */
    fun isClear(firstKm: Double, secondKm: Double?): Boolean = secondKm == null || secondKm >= firstKm * 2
}
