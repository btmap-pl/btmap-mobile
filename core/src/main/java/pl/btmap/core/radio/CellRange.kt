package pl.btmap.core.radio

import pl.btmap.core.model.Band
import pl.btmap.core.model.Rat

/**
 * How far a cell is usually heard, by its frequency. Not a limit: from further away a neighbour,
 * known only by channel + PCI, is still named, but the match is marked as uncertain.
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
}
