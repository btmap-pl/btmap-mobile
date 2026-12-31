package pl.btmap.core.telephony

import pl.btmap.core.model.Band
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Bands

/** A 5G carrier the modem's own log shows data arriving on. */
data class NrServing(val channel: Int, val pci: Int) {
    val band: Band? get() = Bands.nr(channel)
}

/** Fills in what a phone leaves out about its 5G cell from another place where the same phone does say it. */
object NrNaming {

    /**
     * The carrier list with the channel of 5G carriers that Android gives without one (Samsung), when
     * the modem's log has a single carrier it can be: same PCI, in the frequency range Android names.
     */
    fun channels(list: List<PhysicalChannel>, heard: List<NrServing>): List<PhysicalChannel> {
        if (heard.isEmpty()) return list
        val taken = list.filter { it.rat == Rat.NR }.mapNotNullTo(HashSet()) { it.channel }
        return list.map { pc ->
            if (pc.rat != Rat.NR || pc.channel != null) return@map pc
            val same = heard.filter { h ->
                h.channel !in taken && h.band != null && (pc.pci == null || pc.pci == h.pci) && (pc.range == null || h.band in pc.range)
            }.singleOrNull() ?: return@map pc
            taken += same.channel
            pc.copy(channel = same.channel, pci = same.pci)
        }
    }

    /** The 5G leg of NSA as the log shows it, for phones that do not let the carrier list be read. */
    fun leg(heard: List<NrServing>): PhysicalChannel? = heard.filter { it.band != null }.singleOrNull()?.let {
        PhysicalChannel(primary = false, rat = Rat.NR, band = null, channel = it.channel, pci = it.pci, bandwidthKhz = null, downlinkKhz = null)
    }

    /**
     * The serving cell [seen] in the list of cells, completed with the identity the phone is [registered]
     * with. Left alone when the two are different cells, as for a moment during a handover.
     */
    fun complete(seen: CellIdentity, registered: CellIdentity?): CellIdentity {
        if (registered == null || registered.rat != seen.rat) return seen
        fun <T> differ(a: T?, b: T?) = a != null && b != null && a != b
        if (differ(seen.physicalId, registered.physicalId) || differ(seen.channel, registered.channel) || differ(seen.cid, registered.cid)) return seen
        val node = if (seen.cid == null) registered else seen
        return seen.copy(
            plmn = seen.plmn ?: registered.plmn, cid = node.cid, nodeId = node.nodeId, localCellId = node.localCellId,
            areaCode = seen.areaCode ?: registered.areaCode, physicalId = seen.physicalId ?: registered.physicalId,
            channel = seen.channel ?: registered.channel, band = seen.band ?: registered.band,
        )
    }
}
