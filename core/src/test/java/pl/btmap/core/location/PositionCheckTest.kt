package pl.btmap.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.NetworkMode
import pl.btmap.core.model.NetworkSnapshot
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState

class PositionCheckTest {
    private var now = 1_000_000L
    private val check = PositionCheck { now }

    private fun sim(plmn: Plmn, camped: Boolean = true): SimState {
        val cell = Cell(CellIdentity(Rat.LTE, plmn, 1, 1, 1, 1, 1, 1355, null), CellSignal(rsrp = -90), CellRole.PRIMARY, null, 0)
        return SimState(1, 0, null, plmn, plmn, null, null, NetworkMode.LTE, false, true, if (camped) listOf(cell) else emptyList(), emptyList(), emptyList(), updatedAtMillis = 0)
    }

    private fun on(vararg sims: SimState) = check.onNetworks(NetworkSnapshot(sims.toList(), 0))
    private fun fix(lat: Double, lng: Double, provider: String = "gps") = GeoFix(lat, lng, 5f, null, null, null, now, provider)
    private val lifecell = Plmn("255", "06")

    @Test
    fun `jammed GPS puts a phone on a Ukrainian network in Lima`() {
        on(sim(lifecell))
        assertTrue(check.accept(fix(50.45, 30.52)))
        assertFalse(check.gpsFalse)
        assertFalse(check.accept(fix(-12.05, -77.04)))
        assertTrue(check.gpsFalse)
        // The network still knows the place, and does not hide that GPS is wrong.
        assertTrue(check.accept(fix(50.45, 30.52, "network")))
        assertTrue(check.gpsFalse)
        assertTrue(check.accept(fix(50.46, 30.53)))
        assertFalse(check.gpsFalse)
    }

    @Test
    fun `near a border the network of either side fits`() {
        on(sim(Plmn("260", "06")))
        // Lviv is within half a degree of Poland's box, Kyiv is not.
        assertTrue(check.possible(49.84, 24.03))
        assertFalse(check.possible(50.45, 30.52))
        on(sim(Plmn("260", "06")), sim(lifecell))
        assertTrue(check.possible(50.45, 30.52))
    }

    @Test
    fun `an unknown network, Wi-Fi calling abroad and a long time without service rule nothing out`() {
        assertTrue(check.possible(-12.05, -77.04))
        on(sim(Plmn("716", "10")))
        assertTrue(check.possible(-12.05, -77.04))
        on(sim(lifecell))
        assertFalse(check.possible(-12.05, -77.04))
        on(sim(Plmn("716", "10"), camped = false))
        assertFalse(check.possible(-12.05, -77.04))
        now += 11 * 60_000L
        assertEquals(true, check.possible(-12.05, -77.04))
    }
}
