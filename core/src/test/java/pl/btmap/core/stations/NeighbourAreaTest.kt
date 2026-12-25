package pl.btmap.core.stations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.Rat

class NeighbourAreaTest {
    private var ids = 0L
    /** A site [km] north of the phone at 52°N 21°E. */
    private fun site(name: String, km: Double) = DbSite(name, name, 52.0 + km / 111.2, 21.0, emptyList(), null, emptyList()) to ids++
    private fun lte(site: Pair<DbSite, Long>, mnc: Int, enb: Long, cid: Long, ch: Int, pci: Int?) =
        AreaCell(mnc, Rat.LTE, enb, cid, null, pci, ch, null, site.first, site.second)

    private fun NeighbourArea.at(mnc: Int, ch: Int, pci: Int, rat: Rat = Rat.LTE) = find(mnc, rat, ch, pci, 52.0, 21.0)

    @Test
    fun `a far station with the same pci does not beat a near enb whose sector has it`() {
        val near = site("bliska", 2.0)
        val far = site("daleka", 32.0)
        val area = NeighbourArea(
            listOf(
                // Play: the PCI on B1 (ch 75) is missing, but the same sector on B3 has 100.
                lte(near, 6, 30285, 71, 75, null), lte(near, 6, 30285, 72, 1375, 100),
                lte(far, 6, 31111, 71, 75, 100),
            ), 260,
        )
        val m = area.at(6, 75, 100)!!
        assertEquals(30285L, m.cell.node)
        assertTrue(m.confidence >= NeighbourArea.SURE)
    }

    @Test
    fun `an N! cell is told by the partner's cell on the same mast`() {
        val a = site("maszt A", 5.0)
        val b = site("maszt B", 3.0)
        val area = NeighbourArea(
            listOf(
                // Orange 280285 cell 76 is the sector of T-Mobile 180285 cell 71.
                lte(a, 3, 280285, 76, 75, null), lte(a, 2, 180285, 71, 225, 289),
                lte(b, 3, 270000, 76, 75, null),
            ), 260,
        )
        assertEquals(280285L, area.at(3, 75, 289)!!.cell.node)
        // Without a hint the nearer one is taken, but it is only a guess.
        val guess = area.at(3, 75, 17)!!
        assertEquals(270000L, guess.cell.node)
        assertTrue(guess.confidence < NeighbourArea.SURE)
        // The partner's own cells are never offered as Orange's.
        assertNull(area.at(3, 225, 289))
    }

    @Test
    fun `a known different pci rules a near enb out and the only far one is still named`() {
        val area = NeighbourArea(listOf(lte(site("inna", 1.0), 1, 24102, 11, 1355, 5), lte(site("ta", 38.0), 1, 25000, 11, 1355, 77)), 260)
        val far = area.at(1, 1355, 77)!!
        assertEquals(25000L, far.cell.node)
        assertTrue(far.confidence < NeighbourArea.SURE)
        assertNull(area.at(1, 9999, 77))
    }

    @Test
    fun `5G is never matched to another town, LTE may be`() {
        val far = site("Łódź", 40.0)
        val nr = AreaCell(1, Rat.NR, null, null, null, 210, 640704, 3500, far.first, far.second)
        val area = NeighbourArea(listOf(nr, lte(far, 1, 25000, 11, 6300, 210)), 260)
        assertNull(area.at(1, 640704, 210, Rat.NR))
        assertEquals("Łódź", area.at(1, 6300, 210)!!.cell.site.name)
    }

    @Test
    fun `a 5G cell without channel and number is told by its band and the station's lte pci`() {
        val s = site("play", 2.0)
        val t = site("blizej", 1.5)
        fun nr(at: Pair<DbSite, Long>) = AreaCell(6, Rat.NR, null, null, null, null, null, 3500, at.first, at.second)
        val area = NeighbourArea(listOf(nr(s), lte(s, 6, 30001, 36, 1675, 210), nr(t), lte(t, 6, 30002, 36, 1675, 333)), 260)
        assertEquals("play", area.at(6, 640704, 210, Rat.NR)!!.cell.site.name)
    }

    @Test
    fun `T-Mobile's 5G 2100 repeats the lte pci, its 5G 700 does not`() {
        val near = site("bliska", 1.5)
        val far = site("dalsza", 3.0)
        fun nr(at: Pair<DbSite, Long>, band: Int) = AreaCell(2, Rat.NR, null, null, null, null, null, band, at.first, at.second)
        val area = NeighbourArea(
            listOf(near, far).flatMap { listOf(nr(it, 2100), nr(it, 700)) } + lte(near, 2, 130001, 11, 1450, 333) + lte(far, 2, 130002, 11, 1450, 210), 260,
        )
        val n1 = area.at(2, 426290, 210, Rat.NR)!!
        assertEquals("dalsza", n1.cell.site.name)
        assertTrue(n1.confidence >= NeighbourArea.SURE)
    }

    @Test
    fun `the 5G leg is taken to be on the mast of its lte cell`() {
        val near = site("bliska", 1.5)
        val anchor = site("kotwica", 2.0)
        fun nr(at: Pair<DbSite, Long>) = AreaCell(3, Rat.NR, null, null, null, null, null, 700, at.first, at.second)
        val area = NeighbourArea(listOf(nr(near), nr(anchor)), 260)
        assertEquals("bliska", area.at(3, 153150, 194, Rat.NR)!!.cell.site.name)
        assertEquals("kotwica", area.find(3, Rat.NR, 153150, 194, 52.0, 21.0, anchor.first)!!.cell.site.name)
    }

    /** Ten eNBs of Plus on one channel, 300 m apart, none with a known PCI. */
    private fun city() = (1..10).map { lte(site("ulica $it", 0.3 * it), 1, 24000L + it, 11, 1355, null) }

    @Test
    fun `in a city a station several km away is not named because of its pci`() {
        val far = lte(site("za miastem", 9.0), 1, 25000, 11, 1355, 77)
        val m = NeighbourArea(city() + far, 260).at(1, 1355, 77)!!
        assertTrue("${m.cell.site.name} ${m.confidence}", m.confidence < NeighbourArea.LIKELY)
        // The same station in the country, where nothing is nearer, is.
        assertTrue(NeighbourArea(listOf(far), 260).at(1, 1355, 77)!!.confidence >= NeighbourArea.SURE)
        // And in the city the one with this PCI a few streets away.
        val near = lte(site("obok", 1.2), 1, 25001, 11, 1355, 77)
        val n = NeighbourArea(city() + far + near, 260).at(1, 1355, 77)!!
        assertEquals("obok", n.cell.site.name)
        assertTrue(n.confidence >= NeighbourArea.SURE)
    }

    @Test
    fun `a cell the phone was served by is known by its enb`() {
        val served = CellIdentity(
            rat = Rat.LTE, plmn = null, cid = 24007L * 256 + 11, nodeId = 24007, localCellId = 11, areaCode = null,
            physicalId = 77, channel = 1355, band = null,
        )
        val m = NeighbourArea(city(), 260).find(1, Rat.LTE, 1355, 77, 52.0, 21.0, served = listOf(served))!!
        assertEquals(24007L, m.cell.node)
        assertTrue(m.confidence >= NeighbourArea.SURE)
    }

    @Test
    fun `a doubtful 5G station is not named, except on the mast of the lte anchor`() {
        fun nr(at: Pair<DbSite, Long>, pci: Int?) = AreaCell(1, Rat.NR, null, null, null, pci, null, 2600, at.first, at.second)
        val near = (1..8).map { site("ulica $it", 0.4 * it) }
        val cells = near.map { nr(it, null) }
        // The PCI is only listed on a station out of town: the near ones without a PCI are as likely.
        val far = NeighbourArea(cells + nr(site("daleka", 6.0), 210), 260).at(1, 520110, 210, Rat.NR)!!
        assertTrue("${far.cell.site.name} ${far.confidence}", far.confidence < NeighbourArea.LIKELY)
        val listed = NeighbourArea(cells + nr(site("bliska", 0.9), 210), 260).at(1, 520110, 210, Rat.NR)!!
        assertEquals("bliska", listed.cell.site.name)
        assertTrue(listed.confidence >= NeighbourArea.SURE)
        val leg = NeighbourArea(cells, 260).find(1, Rat.NR, 520110, 210, 52.0, 21.0, near[0].first)!!
        assertEquals("ulica 1", leg.cell.site.name)
        assertTrue(leg.confidence >= NeighbourArea.LIKELY)
    }

    @Test
    fun `Plus has other PCIs on each band, and its sectors tell the missing one`() {
        val wrong = site("inne pasmo", 0.8)
        val right = site("sasiedni sektor", 1.2)
        val cells = city() + listOf(
            // The same PCI on another band says nothing about this eNB in Plus.
            lte(wrong, 1, 25001, 1, 1355, null), lte(wrong, 1, 25001, 11, 3526, 88),
            lte(right, 1, 25002, 1, 1355, 87), lte(right, 1, 25002, 2, 1355, null),
        )
        val m = NeighbourArea(cells, 260).at(1, 1355, 88)!!
        assertEquals(25002L, m.cell.node)
        assertTrue("${m.confidence}", m.confidence >= NeighbourArea.SURE)
        // Sectors numbered the other way round.
        assertEquals(25002L, NeighbourArea(cells, 260).at(1, 1355, 86)!!.cell.node)
    }
}
