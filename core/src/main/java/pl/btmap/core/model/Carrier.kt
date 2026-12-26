package pl.btmap.core.model

/** How sure we are which cell a component carrier is. */
enum class CarrierSource {
    /** The modem reported the cell itself (PCell, or an SCell listed as secondary serving). */
    REPORTED,
    /** Matched from the bandwidth list against cells learned on the same eNB / measured now. */
    LEARNED,
    /** Band deduced from the BTMap station: the only band on the site not used by another carrier. */
    STATION,
    /** Only the bandwidth is known. */
    UNKNOWN,
}

/**
 * How the modem names a carrier's frequency when it gives no band (Android's FrequencyRange), as
 * Samsung phones with MediaTek modems do for every carrier but the one the phone camps on.
 */
enum class FrequencyRange(val label: String, private val mhz: ClosedRange<Double>) {
    LOW("<1 GHz", 0.0..1_000.0), MID("1–3 GHz", 1_000.0..3_000.0), HIGH("3–6 GHz", 3_000.0..6_000.0), MMWAVE("mmWave", 6_000.0..100_000.0);

    operator fun contains(band: Band?): Boolean = band?.downlinkMhz?.let { it in mhz } ?: true
}

/** One component carrier of the current connection (LTE CA, or the NR leg of EN-DC). */
data class Carrier(
    val rat: Rat,
    val isPrimary: Boolean,
    val band: Band?,
    val channel: Int?,
    val physicalId: Int?,
    val bandwidthKhz: Int?,
    val source: CarrierSource,
    /** The measured cell, when there is one (signal for the carrier). */
    val cell: Cell?,
    /** Best known identity: the measured cell's, or one learned earlier on this channel. */
    val identity: CellIdentity? = cell?.identity,
    /** Age of [cell]'s signal when it comes from an earlier measurement (the modem reports SCells only now and then). */
    val signalAgeMs: Long? = null,
    /** Set when the modem reports it; what is known of a carrier without a band. */
    val range: FrequencyRange? = null,
    /** Width of the uplink on this carrier, 0 = the phone only receives on it; null when unknown. */
    val uplinkKhz: Int? = null,
) {
    val bandwidthMhz: Int? get() = bandwidthKhz?.let { it / 1000 }

    /** "20", "1,4" — LTE has 1.4 MHz carriers, so integer MHz is not enough. */
    val bandwidthLabel: String?
        get() = bandwidthKhz?.let { if (it % 1000 == 0) "${it / 1000}" else "%.1f".format(it / 1000.0) }
}
