package pl.btmap.modem

import pl.btmap.core.model.Band
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Bands
import pl.btmap.modem.qualcomm.DownlinkStats
import kotlin.math.roundToInt

/** What a carrier of the data SIM uses now: MIMO layers, modulation and how well blocks get through. */
data class LinkReading(
    val rat: Rat,
    val band: Band,
    /** PCI at the time of the measurement; the reading does not outlive the cell. */
    val physicalId: Int?,
    val layers: Int,
    /** Bits per symbol: 2 = QPSK, 4 = 16QAM, 6 = 64QAM, 8 = 256QAM, 10 = 1024QAM. */
    val bitsPerSymbol: Int,
    /** Wall-clock time of the measurement. */
    val at: Long,
    /** Average modulation and coding scheme, 0–28: how much data the network dares to put in a block. */
    val mcs: Int? = null,
    /** Share (0–1) of received blocks that arrived damaged and had to be sent again. */
    val errors: Double? = null,
    /** [bitsPerSymbol] of what the phone sends. */
    val uplinkBits: Int? = null,
) {
    /** "4×4". */
    val mimoLabel: String get() = "$layers×$layers"

    val modulationLabel: String get() = label(bitsPerSymbol)
    val uplinkLabel: String? get() = uplinkBits?.let(::label)

    /** "3%"; "<1%" when there were some, but few. */
    val errorsLabel: String? get() = errors?.let { if (it > 0 && it < 0.01) "<1%" else "${(it * 100).roundToInt()}%" }

    private fun label(bits: Int) = if (bits <= 2) "QPSK" else "${1 shl bits}QAM"

    fun isFor(carrier: Carrier, now: Long): Boolean =
        carrier.rat == rat && carrier.band?.number == band.number && now - at in 0..MAX_AGE_MS &&
            (physicalId == null || carrier.physicalId == null || physicalId == carrier.physicalId)

    companion object {
        const val MAX_AGE_MS = 60_000L

        /** A mode counts as used when at least this share of the data blocks had it. */
        private const val MIN_SHARE = 0.2

        /**
         * The network picks layers and modulation anew for every block. Shown is the highest one that a
         * fair share of them used: neither a single lucky block nor the average, which no block had.
         */
        fun used(shares: Map<Int, Double>): Int? = shares.filterValues { it >= MIN_SHARE }.keys.maxOrNull()

        /**
         * Reading of a carrier measured while the data SIM had the carriers [before] and [after]. The modem
         * usually says which cell it is; otherwise null when it is not certain which of the carriers.
         */
        fun of(use: LinkUse, before: List<Carrier>, after: List<Carrier>, at: Long): LinkReading? {
            val band: Band
            val pci: Int?
            if (use.channel != null) {
                band = Bands.lte(use.channel) ?: return null
                pci = use.physicalId
            } else {
                band = use.bandIn(before, after) ?: return null
                fun pci(carriers: List<Carrier>) = carriers.singleOrNull { it.rat == use.rat && it.band == band }?.physicalId
                pci = pci(before)
                if (pci != pci(after)) return null
            }
            return LinkReading(
                use.rat, band, pci, used(use.layers) ?: return null, used(use.modulation) ?: return null, at,
                mcs = use.mcs?.roundToInt(), errors = use.errors, uplinkBits = used(use.uplinkModulation),
            )
        }

        /** From Qualcomm's modem log, which does not say the carrier: only when the SIM has one of that technology. */
        fun of(stats: DownlinkStats, rat: Rat, carriers: List<Carrier>, at: Long): LinkReading? {
            val carrier = carriers.singleOrNull { it.rat == rat } ?: return null
            return LinkReading(
                rat, carrier.band ?: return null, carrier.physicalId,
                used(stats.layers) ?: return null, used(stats.modulation) ?: return null, at, stats.mcsAvg.roundToInt(), stats.bler,
            )
        }

        /** [old] readings with those of a new measurement put in place of theirs; outdated ones are dropped. */
        fun merge(old: List<LinkReading>, new: List<LinkReading>, now: Long): List<LinkReading> =
            new + old.filter { o -> now - o.at in 0..MAX_AGE_MS && new.none { it.rat == o.rat && it.band.number == o.band.number } }
    }
}
