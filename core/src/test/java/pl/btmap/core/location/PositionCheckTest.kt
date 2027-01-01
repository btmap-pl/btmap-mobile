package pl.btmap.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private fun at(place: Pair<Double, Double>, provider: String = "gps", accuracy: Float = 5f) =
        check.accept(GeoFix(place.first, place.second, accuracy, null, null, null, now, provider))
    private fun after(seconds: Int) { now += seconds * 1000L }
    private val kyiv = 50.450 to 30.523
    private val kyivNear = 50.452 to 30.526
    private val simferopol = 45.052 to 33.975

    @Test
    fun `a jump within the country is refused and the network takes over`() {
        on(sim(lifecell))
        assertTrue(at(kyiv)); after(1)
        assertTrue(at(kyivNear, "network", 30f)); after(1)
        assertTrue(at(kyiv)); after(1)
        assertFalse(at(simferopol))
        assertEquals(GpsTrouble.PLACE, check.trouble)
        // Jamming can last for hours; meanwhile the phone moves on with the network.
        repeat(3 * 60) { after(60); assertTrue(at(kyivNear, "network", 30f)); assertFalse(at(simferopol)) }
        assertTrue(at(kyivNear))
        assertNull(check.trouble)
    }

    @Test
    fun `without the network position a jump is refused until the phone could have got there`() {
        on(sim(lifecell))
        assertTrue(at(kyiv)); after(1)
        assertFalse(at(simferopol)); after(600)
        assertFalse(at(simferopol)); after(5)
        // The true place is believed at once.
        assertTrue(at(kyivNear))
        assertNull(check.trouble)
    }

    @Test
    fun `recording that starts under jamming recovers with the first network position`() {
        on(sim(lifecell))
        assertTrue(at(simferopol)); after(3)
        assertTrue(at(simferopol)); after(1)
        assertTrue(at(kyiv, "network", 900f))
        assertEquals(GpsTrouble.PLACE, check.trouble); after(1)
        assertFalse(at(simferopol)); after(60)
        assertTrue(at(kyivNear))
        assertNull(check.trouble)
    }

    @Test
    fun `the network position known first exposes a false GPS`() {
        on(sim(lifecell))
        assertTrue(at(kyiv, "network", 1500f)); after(2)
        assertFalse(at(simferopol))
        assertEquals(GpsTrouble.PLACE, check.trouble)
    }

    @Test
    fun `after a false start the network says which of two GPS places is true`() {
        on(sim(lifecell))
        // The network position is too rough to speak against GPS, then a good one comes.
        assertTrue(at(kyiv, "network", 50_000f)); after(1)
        assertTrue(at(simferopol)); after(1)
        assertFalse(at(kyiv))
        assertTrue(at(kyivNear, "network", 40f)); after(1)
        assertTrue(at(kyiv))
        assertNull(check.trouble)
    }

    @Test
    fun `an ordinary drive, a tunnel, a fast train and a rough network position raise no alarm`() {
        on(sim(Plmn("260", "06")))
        var lat = 52.0
        // 140 km/h with the position from distant cells 12 km off.
        repeat(600) { after(1); lat += 39.0 / 111_320; assertTrue(at(lat to 21.0)); if (it % 20 == 0) at(lat + 0.11 to 21.0, "network", 2500f); assertNull(check.trouble) }
        after(300); lat += 300 * 39.0 / 111_320
        assertTrue(at(lat to 21.0))
        // 320 km/h, a fix every 5 s.
        repeat(100) { after(5); lat += 5 * 89.0 / 111_320; assertTrue(at(lat to 21.0)) }
        assertNull(check.trouble)
    }

    @Test
    fun `a wrong network position does not take the place of a GPS known to be right`() {
        on(sim(Plmn("260", "06")))
        val warsaw = 52.230 to 21.011
        assertTrue(at(warsaw, "network", 30f)); after(1)
        assertTrue(at(warsaw)); after(1)
        // A router moved from Krakow: the network is wrong, before and after a break in GPS.
        at(50.06 to 19.94, "network", 30f)
        assertNull(check.trouble); after(1)
        assertTrue(at(warsaw)); after(3600)
        at(50.06 to 19.94, "network", 30f); after(1)
        assertTrue(at(warsaw))
        assertNull(check.trouble)
    }

    @Test
    fun `landing in another country is not a jump`() {
        on(sim(Plmn("260", "06")))
        assertTrue(at(52.166 to 20.967)); after(40 * 60)
        on(sim(Plmn("226", "10")))
        assertTrue(at(44.571 to 26.085))
        assertNull(check.trouble)
    }

    @Test
    fun `a position put together by the system is not believed when it repeats the false GPS`() {
        on(sim(lifecell))
        assertTrue(at(kyiv)); after(1)
        assertFalse(at(simferopol, "fused"))
        assertNull(check.trouble)
        assertTrue(at(kyivNear, "fused"))
    }

    @Test
    fun `a clock set back during a drive does not turn a true GPS down`() {
        on(sim(Plmn("260", "06")))
        var lat = 52.0
        assertTrue(at(lat to 21.0, "network", 30f)); assertTrue(at(lat to 21.0))
        now -= 3_600_000L
        // 100 km/h for over an hour, past the moment the clock was set back at.
        repeat(400) { after(10); lat += 10 * 28.0 / 111_320; assertTrue("after ${it * 10} s", at(lat to 21.0)); assertNull(check.trouble) }
    }
}
