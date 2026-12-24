package pl.btmap.core.telephony

import org.json.JSONArray
import org.json.JSONObject
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.location.Geo
import pl.btmap.core.radio.Bands
import pl.btmap.core.radio.CellRange
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Learns full identities of cells the phone has been served by, keyed by what neighbour
 * measurements carry: PLMN + RAT + channel + physical id. Neighbours and carrier-aggregation
 * secondaries are reported without CI/TAC/bandwidth; once a cell has been a primary cell, this
 * fills those in.
 *
 * PCIs repeat across the country, so each cell also remembers where the phone was when it was
 * served by it, and its identity is given only near that place (see [CellRange]).
 */
class CellDictionary(private val file: File? = null) {

    private data class Key(val plmn: String, val rat: Rat, val channel: Int, val physicalId: Int)

    private class Learned(val id: CellIdentity, val lat: Double?, val lng: Double?)

    private val byPhysical = ConcurrentHashMap<Key, Learned>()

    /** Where the phone is (latitude, longitude); null while unknown, then nothing is ruled out. */
    @Volatile var here: Pair<Double, Double>? = null
    @Volatile private var dirty = false

    init {
        file?.let { runCatching { load(it) } }
    }

    /**
     * @param trustedBandwidth the cell's bandwidth came from ServiceState. Many modems (MIUI/MediaTek)
     * report a bogus 1.4 MHz in CellIdentity, so an untrusted value never replaces a known one.
     */
    fun learn(plmn: Plmn?, cell: Cell, trustedBandwidth: Boolean = false) {
        val id = cell.identity
        if (id.learned || id.cid == null) return
        val p = (id.plmn ?: plmn)?.numeric ?: return
        val key = Key(p, id.rat, id.channel ?: return, id.physicalId ?: return)
        val old = byPhysical[key]
        // The same PCI elsewhere is another cell: what was known about it does not carry over.
        val previous = old?.id?.takeIf { it.cid == id.cid }
        // Keep a known bandwidth when a later sample (e.g. SCell, idle) lacks it.
        val bandwidth = if (trustedBandwidth) id.bandwidthKhz ?: previous?.bandwidthKhz
        else previous?.bandwidthKhz ?: id.bandwidthKhz
        val merged = id.copy(bandwidthKhz = bandwidth, operatorAlpha = null)
        val at = here
        val moved = at != null && (old?.lat == null || old.lng == null || Geo.distanceMeters(old.lat, old.lng, at.first, at.second) > MOVED_M)
        if (merged != old?.id || moved) {
            val keep = at ?: old?.takeIf { previous != null }?.let { o -> o.lat?.let { la -> o.lng?.let { ln -> la to ln } } }
            byPhysical[key] = Learned(merged, keep?.first, keep?.second)
            dirty = true
        }
    }

    fun lookup(plmn: Plmn?, rat: Rat, channel: Int?, physicalId: Int?): CellIdentity? {
        val p = plmn?.numeric ?: return null
        return byPhysical[Key(p, rat, channel ?: return null, physicalId ?: return null)]?.takeIf(::isNear)?.id
    }

    /**
     * The last cell learned with this channel and PCI, wherever that was: only a guess, for a
     * neighbour that no station database knows.
     */
    fun lookupAnywhere(plmn: Plmn?, rat: Rat, channel: Int, physicalId: Int): CellIdentity? =
        plmn?.numeric?.let { byPhysical[Key(it, rat, channel, physicalId)]?.id }

    /** Bandwidth learned for exactly this cell (its cell id is known), wherever that was. */
    fun bandwidthOf(plmn: Plmn?, id: CellIdentity): Int? {
        val p = (id.plmn ?: plmn)?.numeric ?: return null
        return byPhysical[Key(p, id.rat, id.channel ?: return null, id.physicalId ?: return null)]?.id?.takeIf { it.cid == id.cid }?.bandwidthKhz
    }

    /**
     * Learned within reach of where the phone is now, with some room because the place kept is the
     * phone's, not the mast's. A cell learned before places were kept cannot be
     * checked, so it is not used until the phone is served by it again.
     */
    private fun isNear(l: Learned): Boolean {
        val at = here ?: return true
        val lat = l.lat ?: return false
        val lng = l.lng ?: return false
        return Geo.distanceMeters(lat, lng, at.first, at.second) <= CellRange.maxKm(l.id.band) * 1_250
    }

    /** Every learned carrier of one eNB/gNB. */
    fun carriersOf(plmn: Plmn?, rat: Rat, nodeId: Long?): List<CellIdentity> {
        val p = plmn?.numeric ?: return emptyList()
        if (nodeId == null) return emptyList()
        return byPhysical.entries.filter { it.key.plmn == p && it.key.rat == rat && it.value.id.nodeId == nodeId }
            .map { it.value.id }
    }

    /** Cells the station database lists for eNBs the phone is connected to, by network and eNB. */
    private val listed = ConcurrentHashMap<Pair<String, Long>, List<CellIdentity>>()

    fun setListed(plmn: Plmn, node: Long, cells: List<CellIdentity>) {
        if (listed.size > 200) listed.clear()
        listed[plmn.numeric to node] = cells
    }

    fun hasListed(plmn: Plmn, node: Long) = listed.containsKey(plmn.numeric to node)

    /**
     * Cells of one eNB with this PCI: learned by the phone, else from the station database. Only for
     * a carrier whose PCI the modem reports without its channel; never used to guess carriers.
     */
    fun withPci(plmn: Plmn?, rat: Rat, nodeId: Long?, pci: Int): List<CellIdentity> {
        val p = plmn?.numeric ?: return emptyList()
        if (nodeId == null) return emptyList()
        return carriersOf(plmn, rat, nodeId).filter { it.physicalId == pci }
            .ifEmpty { listed[p to nodeId].orEmpty().filter { it.rat == rat && it.physicalId == pci } }
    }

    /** Fills a neighbour's missing identity from what was learned. */
    fun enrich(plmn: Plmn?, cell: Cell): Cell {
        val id = cell.identity
        if (id.cid != null) return cell
        val known = lookup(id.plmn ?: plmn, id.rat, id.channel, id.physicalId) ?: return cell
        return cell.copy(
            identity = id.copy(
                plmn = id.plmn ?: known.plmn,
                cid = known.cid,
                nodeId = known.nodeId,
                localCellId = known.localCellId,
                areaCode = id.areaCode ?: known.areaCode,
                bandwidthKhz = id.bandwidthKhz ?: known.bandwidthKhz,
                learned = true,
            ),
        )
    }

    val size: Int get() = byPhysical.size

    fun clear() {
        byPhysical.clear()
        dirty = true
    }

    /** Writes learned cells to [file] if anything changed. Call from a background thread. */
    @Synchronized
    fun flush() {
        val target = file ?: return
        if (!dirty) return
        dirty = false
        val array = JSONArray()
        byPhysical.forEach { (k, learned) ->
            val v = learned.id
            array.put(JSONObject().apply {
                put("p", k.plmn); put("r", k.rat.name); put("ch", k.channel); put("pci", k.physicalId)
                v.cid?.let { put("cid", it) }
                v.areaCode?.let { put("ac", it) }
                v.bandwidthKhz?.let { put("bw", it) }
                learned.lat?.let { put("la", Math.round(it * 1e4) / 1e4) }
                learned.lng?.let { put("ln", Math.round(it * 1e4) / 1e4) }
            })
        }
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(array.toString())
        tmp.renameTo(target)
    }

    private fun load(source: File) {
        if (!source.exists()) return
        val array = JSONArray(source.readText())
        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            val rat = Rat.valueOf(o.getString("r"))
            val plmn = Plmn.parse(o.getString("p")) ?: continue
            val channel = o.getInt("ch")
            val cid = if (o.has("cid")) o.getLong("cid") else null
            val split = cid?.let {
                when (rat) {
                    Rat.LTE -> pl.btmap.core.radio.CellMath.splitEci(it)
                    Rat.NR -> pl.btmap.core.radio.CellMath.splitNci(it)
                    Rat.WCDMA -> pl.btmap.core.radio.CellMath.splitUmtsCi(it)
                    Rat.GSM -> null
                }
            }
            val band = when (rat) {
                Rat.LTE -> Bands.lte(channel)
                Rat.NR -> Bands.nr(channel)
                Rat.WCDMA -> Bands.umts(channel)
                Rat.GSM -> Bands.gsm(channel)
            }
            val key = Key(plmn.numeric, rat, channel, o.getInt("pci"))
            val identity = CellIdentity(
                rat = rat, plmn = plmn, cid = cid, nodeId = split?.first, localCellId = split?.second,
                areaCode = if (o.has("ac")) o.getInt("ac") else null, physicalId = key.physicalId,
                channel = channel, band = band, bandwidthKhz = if (o.has("bw")) o.getInt("bw") else null,
            )
            byPhysical[key] = Learned(identity, if (o.has("la")) o.getDouble("la") else null, if (o.has("ln")) o.getDouble("ln") else null)
        }
    }

    private companion object {
        /** The remembered place follows the phone in steps, so the file is not rewritten all the time. */
        const val MOVED_M = 1_000
    }
}
