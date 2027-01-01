package pl.btmap.core.coverage

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.btmap.core.LiveState
import pl.btmap.core.location.GeoFix
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.CarrierSource
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.NetworkMode
import pl.btmap.core.model.NetworkSnapshot
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.core.radio.Bands

class CoverageRecorderTest {
    /** These tests are about recording; the privacy zone around the start has its own tests. */
    private fun CoverageRecorder.noPrivacy() = apply { privacyRadiusM = 0 }

    @get:Rule val tmp = TemporaryFolder()

    private val plus = Plmn("260", "01")

    private fun carrier(earfcn: Int, rsrp: Int?, primary: Boolean, age: Long? = null): Carrier {
        val id = CellIdentity(Rat.LTE, plus, 1, 1, 1, 1, 1, earfcn, Bands.lte(earfcn))
        val cell = rsrp?.let { Cell(id, CellSignal(rsrp = it), if (primary) CellRole.PRIMARY else CellRole.SECONDARY, null, 0) }
        return Carrier(Rat.LTE, primary, id.band, earfcn, 1, 20_000, CarrierSource.REPORTED, cell, id, age)
    }

    private fun state(accuracy: Float, vararg carriers: Carrier, lat: Double = 52.4192, lng: Double = 21.3044, mode: NetworkMode = NetworkMode.LTE) = LiveState(
        snapshot = NetworkSnapshot(
            listOf(
                SimState(
                    1, 0, "Plus", plus, plus, null, "Plus", mode, false, true,
                    emptyList(), emptyList(), carriers.toList(), updatedAtMillis = 0,
                ),
            ),
            0,
        ),
        fix = GeoFix(lat, lng, accuracy, null, null, null, System.currentTimeMillis(), "gps"),
    )

    @Test
    fun `records every measured band once per cell`() {
        val rec = CoverageRecorder(tmp.newFile("q.json")).noPrivacy()
        val s = state(10f, carrier(1355, -100, true), carrier(3526, -105, false, age = 2_000), carrier(6300, null, false))
        rec.record(s)
        rec.record(s)
        assertEquals(2, rec.pending)
    }

    @Test
    fun `skips imprecise fixes and stale scell values`() {
        val rec = CoverageRecorder(tmp.newFile("q.json")).noPrivacy()
        rec.record(state(200f, carrier(1355, -100, true)))
        rec.record(state(10f, carrier(3526, -105, false, age = 40_000)))
        assertEquals(0, rec.pending)
    }

    @Test
    fun `aggregated bands are marked, also after a restart`() {
        val f = tmp.newFile("q.json")
        CoverageRecorder(f).noPrivacy().apply {
            record(state(10f, carrier(1355, -100, true)))
            // The same square again, now with a second band: worth recording once more.
            record(state(10f, carrier(1355, -100, true), carrier(3526, -105, false)))
            flush()
        }
        val saved = org.json.JSONArray(f.readText())
        assertEquals(listOf(false, true, true), (0 until saved.length()).map { saved.getJSONObject(it).optBoolean("ca") })
        assertEquals(3, CoverageRecorder(f).pending)
    }

    @Test
    fun `4G+ counts also when Android does not list the second band`() {
        val f = tmp.newFile("q.json")
        CoverageRecorder(f).noPrivacy().apply { record(state(10f, carrier(1355, -100, true), mode = NetworkMode.LTE_CA)); flush() }
        assertEquals(true, org.json.JSONArray(f.readText()).getJSONObject(0).getBoolean("ca"))
    }

    @Test
    fun `measurements the server turned down are counted`() {
        assertEquals(12, CoverageRecorder.refusedIn("{\"accepted\":0}", 12))
        assertEquals(0, CoverageRecorder.refusedIn("{\"accepted\":12}", 12))
        assertEquals(0, CoverageRecorder.refusedIn("<html>", 12))
    }

    @Test
    fun `queue survives a restart`() {
        val f = tmp.newFile("q.json")
        CoverageRecorder(f).noPrivacy().apply { record(state(10f, carrier(1355, -100, true))); flush() }
        assertEquals(1, CoverageRecorder(f).pending)
    }

    @Test
    fun `bridges a short gap along a drive`() {
        val rec = CoverageRecorder(tmp.newFile("q.json")).noPrivacy()
        rec.record(state(10f, carrier(1355, -90, true)))
        // ~440 m further north: every grid row from 52.419 to 52.423 gets a reading, none skipped.
        rec.record(state(10f, carrier(1355, -110, true), lat = 52.4232))
        assertEquals(5, rec.pending)
    }

    @Test
    fun `does not bridge a jump`() {
        val rec = CoverageRecorder(tmp.newFile("q.json")).noPrivacy()
        rec.record(state(10f, carrier(1355, -90, true)))
        rec.record(state(10f, carrier(1355, -110, true), lat = 52.4392)) // ~2.2 km
        assertEquals(2, rec.pending)
    }

    @Test
    fun `only good positions are exact, and they are sent as such only with consent`() {
        val f = tmp.newFile("q.json")
        val rec = CoverageRecorder(f).noPrivacy()
        rec.record(state(10f, carrier(1355, -90, true)))
        // Further along, with squares in between worked out; then a poor position.
        rec.record(state(10f, carrier(1355, -90, true), lat = 52.4232))
        rec.record(state(30f, carrier(1355, -90, true), lat = 52.4242))
        rec.flush()
        fun exactIn(a: org.json.JSONArray) = (0 until a.length()).filter { a.getJSONObject(it).optBoolean("exact") }.map { a.getJSONObject(it).getDouble("lat") }
        assertEquals(listOf(52.4192, 52.4232), exactIn(org.json.JSONArray(f.readText())))
        val queued = CoverageRecorder(f).noPrivacy()
        val samples = listOf(CoverageSample(52.4192, 21.3044, "260", "01", "LTE", "1800", -90, exact = true))
        assertEquals(emptyList<Double>(), exactIn(queued.encode(samples)))
        queued.exactPlaces = true
        assertEquals(listOf(52.4192), exactIn(queued.encode(samples)))
    }
}
