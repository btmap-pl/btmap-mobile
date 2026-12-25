package pl.btmap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.btmap.core.api.NodeKey
import pl.btmap.core.api.Station
import pl.btmap.core.location.GeoFix
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.stations.StationRepository

class LiveStateTest {
    private fun at(lat: Double, lng: Double) = GeoFix(lat, lng, null, null, null, null, 0, null)
    private fun nr(plmn: Plmn, cid: Long?, node: Long?, channel: Int, pci: Int) =
        CellIdentity(rat = Rat.NR, plmn = plmn, cid = cid, nodeId = node, localCellId = null, areaCode = null, physicalId = pci, channel = channel, band = null)
    private fun entry(id: CellIdentity, fix: GeoFix) =
        LogEntry("k", 0, id.plmn, id, 0, 0, null, fix, 1, CellSignal(), CellRole.SECONDARY, true, null, emptyList(), fix)
    private fun station(name: String, lat: Double, lng: Double) = Station(name, name, name, null, lat, lng, emptyList(), emptyList(), true)

    @Test
    fun `a logged 5G cell keeps its station when the phone has gone far away`() {
        val id = nr(Plmn("260", "06"), 14049315, 54880, 639072, 165)
        val warsaw = station("Murmańska", 52.238, 21.129)
        val state = LiveState(fix = at(50.06, 19.94), stations = mapOf(NodeKey.of(id)!! to warsaw))
        assertEquals(warsaw, state.stationOf(entry(id, at(52.24, 21.12))))
        assertNull(state.stationOf(id))
    }

    @Test
    fun `a logged 5G cell without a number shows the matched station`() {
        val orange = Plmn("260", "03")
        val id = nr(orange, null, null, 153150, 194)
        val caught = at(52.35, 21.25)
        val near = station("Orange", 52.36, 21.25)
        val match = StationRepository.NeighbourMatch(near, null, null, null, 0.6)
        val state = LiveState(neighbours = mapOf(NeighbourKey.of(id, orange, caught)!! to match))
        assertEquals(near, state.stationOf(entry(id, caught)))
        assertEquals(match, state.matchOf(entry(id, caught)))
    }
}
