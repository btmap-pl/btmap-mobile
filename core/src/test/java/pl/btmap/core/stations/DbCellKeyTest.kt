package pl.btmap.core.stations

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat

class DbCellKeyTest {
    private val plus = Plmn("260", "01")
    private fun id(rat: Rat, cid: Long?, node: Long? = null, local: Int? = null) = CellIdentity(
        rat = rat, plmn = plus, cid = cid, nodeId = node, localCellId = local,
        areaCode = null, physicalId = null, channel = null, band = null,
    )

    @Test
    fun `cells are keyed like the station database stores them`() {
        // LTE: eNB + local cell id, also from the full ECI alone.
        assertEquals(DbCellKey(plus, Rat.LTE, 15087, 2), DbCellKey.of(id(Rat.LTE, 15087L * 256 + 2)))
        // UMTS: RNC + 16-bit cell id from the 28-bit cell identity.
        assertEquals(DbCellKey(plus, Rat.WCDMA, 100, 4321), DbCellKey.of(id(Rat.WCDMA, 100L * 65536 + 4321)))
        // GSM: cell id only.
        assertEquals(DbCellKey(plus, Rat.GSM, null, 7), DbCellKey.of(id(Rat.GSM, 7)))
        // NR needs gNB and local cell id.
        assertEquals(null, DbCellKey.of(id(Rat.NR, 123456789L)))
        assertEquals(DbCellKey(plus, Rat.NR, 900, 1), DbCellKey.of(id(Rat.NR, 123L, node = 900, local = 1)))
    }
}
