package pl.btmap.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.Rat

class ModemCellsTest {
    private fun cell(channel: Int?, pci: Int, rsrp: Int, snr: Int? = null, role: CellRole = CellRole.NEIGHBOUR) = Cell(
        CellIdentity(rat = Rat.LTE, plmn = null, cid = null, nodeId = null, localCellId = null, areaCode = null, physicalId = pci, channel = channel, band = null),
        CellSignal(rsrp = rsrp, snr = snr), role, null, 0,
    )

    @Test fun addsWhatAndroidDoesNotList() {
        val listed = listOf(cell(1300, 1, -90, 12, CellRole.PRIMARY), cell(1300, 2, -105, 0))
        val merged = ModemCells.merge(listed, listOf(cell(1300, 1, -91, 9), cell(1300, 2, -106, -3), cell(6300, 5, -99, 4)))
        assertEquals(listOf(1, 2, 5), merged.map { it.identity.physicalId })
        // Android's own figures stay; its placeholder 0 for a neighbour gives way to the measured SINR.
        assertEquals(listOf(-90 to 12, -105 to -3, -99 to 4), merged.map { it.signal.rsrp to it.signal.snr })
        assertEquals(CellRole.PRIMARY, merged.first().role)
    }

    @Test fun cellListedWithoutAChannelIsNotRepeated() {
        val listed = listOf(cell(null, 7, -95))
        assertEquals(1, ModemCells.merge(listed, listOf(cell(1300, 7, -96))).size)
    }

    @Test fun nothingFromTheModemChangesNothing() {
        val listed = listOf(cell(1300, 1, -90))
        assertSame(listed, ModemCells.merge(listed, emptyList()))
    }
}
