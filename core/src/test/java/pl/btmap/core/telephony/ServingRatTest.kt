package pl.btmap.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.NetworkMode
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Bands
import pl.btmap.core.radio.CellMath

class ServingRatTest {

    private val plus = Plmn("260", "01")

    private fun lte(pci: Int, eci: Long, role: CellRole) = Cell(
        identity = CellIdentity(
            rat = Rat.LTE, plmn = plus, cid = eci, nodeId = CellMath.splitEci(eci).first,
            localCellId = CellMath.splitEci(eci).second, areaCode = 11002, physicalId = pci, channel = 1355,
            band = Bands.lte(1355),
        ),
        signal = CellSignal(rsrp = -100), role = role, taDistanceMeters = null, timestampNanos = 0,
    )

    private fun nr(pci: Int, role: CellRole, nci: Long? = null) = Cell(
        identity = CellIdentity(
            rat = Rat.NR, plmn = plus, cid = nci, nodeId = null, localCellId = null, areaCode = null,
            physicalId = pci, channel = 518910, band = Bands.nr(518910),
        ),
        signal = CellSignal(ssRsrp = -105), role = role, taDistanceMeters = null, timestampNanos = 0,
    )

    private fun roles(cells: List<Cell>) = cells.map { "${it.rat}:${it.identity.physicalId}:${it.role}" }

    @Test
    fun `under LTE a registered NR cell is the NSA leg`() {
        val cells = listOf(lte(217, 13551L * 256 + 12, CellRole.PRIMARY), nr(622, CellRole.PRIMARY))
        assertEquals(listOf("LTE:217:PRIMARY", "NR:622:SECONDARY"), roles(ServingRat.correct(cells, Rat.LTE)))
    }

    @Test
    fun `under NR the LTE cell is only measured`() {
        val cells = listOf(lte(217, 13551L * 256 + 12, CellRole.PRIMARY), nr(622, CellRole.PRIMARY, nci = 123456789L))
        assertEquals(listOf("LTE:217:NEIGHBOUR", "NR:622:PRIMARY"), roles(ServingRat.correct(cells, Rat.NR)))
    }

    @Test
    fun `an NR-only report under LTE keeps the last anchor`() {
        val anchor = lte(217, 13551L * 256 + 12, CellRole.PRIMARY)
        val cells = listOf(nr(622, CellRole.PRIMARY))
        assertEquals(listOf("LTE:217:PRIMARY", "NR:622:SECONDARY"), roles(ServingRat.correct(cells, Rat.LTE, anchor)))
        // Without a recent anchor the report is left as it is.
        assertEquals(listOf("NR:622:PRIMARY"), roles(ServingRat.correct(cells, Rat.LTE, null)))
    }

    @Test
    fun `unknown registration leaves cells as reported`() {
        val cells = listOf(lte(217, 13551L * 256 + 12, CellRole.PRIMARY), nr(622, CellRole.PRIMARY))
        assertEquals(roles(cells), roles(ServingRat.correct(cells, null)))
    }

    @Test
    fun `mode follows the data registration`() {
        // Registered on NR: SA, whatever the display override says.
        assertEquals(NetworkMode.NR_SA, ServingRat.mode(Rat.LTE, Rat.NR, overrideNsa = true, overrideAdvanced = false, overrideLteCa = false, bandwidthCount = 1))
        // LTE registration with an NR "primary" and the NSA override: NSA, not SA.
        assertEquals(NetworkMode.NR_NSA, ServingRat.mode(Rat.NR, Rat.LTE, overrideNsa = true, overrideAdvanced = false, overrideLteCa = false, bandwidthCount = 2))
        // LTE registration, no override: LTE, never SA.
        assertEquals(NetworkMode.LTE_CA, ServingRat.mode(Rat.NR, Rat.LTE, overrideNsa = false, overrideAdvanced = false, overrideLteCa = false, bandwidthCount = 2))
        // Unknown registration: the primary cell decides, as before.
        assertEquals(NetworkMode.NR_SA, ServingRat.mode(Rat.NR, null, overrideNsa = false, overrideAdvanced = false, overrideLteCa = false, bandwidthCount = 1))
        assertEquals(NetworkMode.NR_NSA, ServingRat.mode(Rat.NR, null, overrideNsa = true, overrideAdvanced = false, overrideLteCa = false, bandwidthCount = 1))
        assertEquals(NetworkMode.UMTS, ServingRat.mode(Rat.WCDMA, Rat.WCDMA, overrideNsa = true, overrideAdvanced = false, overrideLteCa = false, bandwidthCount = 0))
    }
}
