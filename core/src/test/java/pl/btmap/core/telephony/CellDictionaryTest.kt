package pl.btmap.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Bands
import pl.btmap.core.radio.CellRange
import java.io.File

class CellDictionaryTest {
    private val play = Plmn("260", "06")
    private val warsaw = 52.2297 to 21.0122
    private val zyrardow = 52.0488 to 20.4459 // ~43 km away
    private val otwock = 52.1053 to 21.2613 // ~22 km away

    private fun cell(rat: Rat, channel: Int, pci: Int, cid: Long?, role: CellRole) = Cell(
        identity = CellIdentity(
            rat = rat, plmn = play, cid = cid, nodeId = cid?.div(256), localCellId = cid?.rem(256)?.toInt(), areaCode = null,
            physicalId = pci, channel = channel, band = if (rat == Rat.NR) Bands.nr(channel) else Bands.lte(channel),
        ),
        signal = CellSignal(rsrp = -100), role = role, taDistanceMeters = null, timestampNanos = 0,
    )

    @Test
    fun `a cell learned in the city does not name a neighbour far outside it`() {
        val dict = CellDictionary()
        dict.here = warsaw
        dict.learn(play, cell(Rat.NR, 636666, 101, 5_000_001, CellRole.PRIMARY))
        dict.learn(play, cell(Rat.LTE, 1300, 55, 6_000_001, CellRole.PRIMARY))

        val n78 = cell(Rat.NR, 636666, 101, null, CellRole.NEIGHBOUR)
        val b3 = cell(Rat.LTE, 1300, 55, null, CellRole.NEIGHBOUR)
        assertEquals(5_000_001L, dict.enrich(play, n78).identity.cid)

        dict.here = otwock
        assertNull(dict.enrich(play, n78).identity.cid)
        dict.here = zyrardow
        assertNull(dict.enrich(play, b3).identity.cid)
        // Still there as a guess for a cell no database knows.
        assertEquals(6_000_001L, dict.lookupAnywhere(play, Rat.LTE, 1300, 55)?.cid)

        // Low bands reach further, but not 30 km.
        dict.here = warsaw
        dict.learn(play, cell(Rat.LTE, 6300, 7, 7_000_001, CellRole.PRIMARY))
        dict.here = 51.96 to 21.0122
        assertNull(dict.enrich(play, cell(Rat.LTE, 6300, 7, null, CellRole.NEIGHBOUR)).identity.cid)
    }

    @Test
    fun `cells learned before places were kept are not trusted, and places survive a restart`() {
        val file = File.createTempFile("dictionary", ".json").apply {
            writeText("""[{"p":"26006","r":"LTE","ch":1300,"pci":55,"cid":6000001}]""")
        }
        val old = CellDictionary(file)
        old.here = warsaw
        val neighbour = cell(Rat.LTE, 1300, 55, null, CellRole.NEIGHBOUR)
        assertNull(old.enrich(play, neighbour).identity.cid)

        old.learn(play, cell(Rat.LTE, 1300, 55, 6_000_001, CellRole.PRIMARY))
        old.flush()
        val again = CellDictionary(file)
        again.here = warsaw
        assertEquals(6_000_001L, again.enrich(play, neighbour).identity.cid)
        file.delete()
    }

    @Test
    fun `cells with one pci in two places are both remembered, each near its own`() {
        val file = File.createTempFile("dictionary", ".json").apply { delete() }
        val dict = CellDictionary(file)
        val neighbour = cell(Rat.LTE, 1300, 55, null, CellRole.NEIGHBOUR)
        dict.here = warsaw
        dict.learn(play, cell(Rat.LTE, 1300, 55, 6_000_001, CellRole.PRIMARY))
        // 7 km away: too far to be sure it is the same cell, although such a cell can reach there.
        dict.here = 52.2927 to 21.0122
        assertNull(dict.enrich(play, neighbour).identity.cid)
        dict.learn(play, cell(Rat.LTE, 1300, 55, 6_100_001, CellRole.PRIMARY))
        dict.flush()
        val again = CellDictionary(file)
        assertEquals(2, again.size)
        for (d in listOf(dict, again)) {
            d.here = 52.2927 to 21.0122
            assertEquals(6_100_001L, d.enrich(play, neighbour).identity.cid)
            d.here = warsaw
            assertEquals(6_000_001L, d.enrich(play, neighbour).identity.cid)
            assertEquals(setOf(6_000_001L, 6_100_001L), d.servedBy(play, Rat.LTE, 1300, 55).map { it.cid }.toSet())
        }
        file.delete()
    }

    @Test
    fun `the usual range follows the band`() {
        assertTrue(CellRange.maxKm(Rat.NR, 636666) < CellRange.maxKm(Rat.LTE, 1300))
        assertTrue(CellRange.maxKm(Rat.LTE, 6300) <= 20.0)
    }
}
