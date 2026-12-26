package pl.btmap.modem

import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Bands

/** An LTE cell as the modem itself measured it, also on bands Android does not list. */
data class ModemCell(
    /** SIM slot; null when the modem does not say. */
    val slot: Int?,
    val channel: Int,
    val physicalId: Int,
    val rsrp: Int,
    val rsrq: Int?,
    val sinr: Int?,
    /** 0 = PCell, 1… = SCell, null = neighbour. */
    val carrier: Int? = null,
) {
    /** As the rest of the app knows cells: a neighbour, until Android or the carrier list says otherwise. */
    fun toCell(timestampNanos: Long) = Cell(
        identity = CellIdentity(
            rat = Rat.LTE, plmn = null, cid = null, nodeId = null, localCellId = null, areaCode = null,
            physicalId = physicalId, channel = channel, band = Bands.lte(channel),
        ),
        signal = CellSignal(rsrp = rsrp, rsrq = rsrq, snr = sinr),
        role = CellRole.NEIGHBOUR,
        taDistanceMeters = null,
        timestampNanos = timestampNanos,
    )
}
