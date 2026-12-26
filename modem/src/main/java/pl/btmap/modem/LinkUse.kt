package pl.btmap.modem

import pl.btmap.core.model.Band
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.Rat

/** How the network used one carrier during a measurement, as shares of the data blocks. */
data class LinkUse(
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
    /** Share (0–1) of received blocks that arrived damaged and had to be sent again. */
    val errors: Double? = null,
    /** The same as [modulation] for what the phone sends; empty when it sent too little. */
    val uplinkModulation: Map<Int, Double> = emptyMap(),
    /** Which cell the carrier is, when the modem said so in the same recording. */
    val channel: Int? = null,
    val physicalId: Int? = null,
) {
    val layersMax: Int get() = layers.keys.maxOrNull() ?: 0
    /** The number of layers used most of the time. */
    val layersMain: Int get() = layers.maxByOrNull { it.value }?.key ?: 0

    /**
     * The band of this carrier, from the data SIM's carriers [before] and [after] the measurement; null
     * when it is not certain: they changed meanwhile, or there are several SCells (the modem numbers
     * them in its own order). Not needed when [channel] is known.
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
