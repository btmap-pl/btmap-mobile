package pl.btmap.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.FrequencyRange
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Bands

class NrNamingTest {
    private fun nr(channel: Int?, pci: Int?, range: FrequencyRange? = null) = PhysicalChannel(false, Rat.NR, null, channel, pci, 10_000, null, range)
    private val digi = NrServing(426_970, 236)

    @Test
    fun `the leg Samsung gives without a channel is named from the modem's log`() {
        val named = NrNaming.channels(listOf(nr(null, 236, FrequencyRange.MID)), listOf(digi)).single()
        assertEquals(426_970, named.channel)
        assertEquals("n1", CarrierResolver.bandOf(named)?.shortName)
        assertEquals("2100", CarrierResolver.bandOf(named)?.label)
    }

    @Test
    fun `another PCI, another range or two that fit stay unnamed`() {
        assertNull(NrNaming.channels(listOf(nr(null, 12)), listOf(digi)).single().channel)
        assertNull(NrNaming.channels(listOf(nr(null, 236, FrequencyRange.HIGH)), listOf(digi)).single().channel)
        assertNull(NrNaming.channels(listOf(nr(null, 236)), listOf(digi, NrServing(636_000, 236))).single().channel)
        // The other one is already in the list, so this is the one left.
        assertEquals(426_970, NrNaming.channels(listOf(nr(636_000, 236), nr(null, 236)), listOf(digi, NrServing(636_000, 236)))[1].channel)
    }

    @Test
    fun `without a carrier list a single carrier heard is the leg`() {
        assertEquals(236, NrNaming.leg(listOf(digi))?.pci)
        assertNull(NrNaming.leg(emptyList()))
        assertNull(NrNaming.leg(listOf(digi, NrServing(636_000, 5))))
    }

    @Test
    fun `an SA cell without its id takes it from the registration, unless that is another cell`() {
        val plmn = Plmn("226", "05")
        fun id(cid: Long?, pci: Int?, channel: Int?) = CellIdentity(Rat.NR, plmn, cid, cid?.let { it shr 12 }, cid?.let { (it and 0xFFF).toInt() }, if (cid == null) null else 700, pci, channel, Bands.nr(channel))
        val registered = id(5_000_000_123, 40, 636_000)
        val whole = NrNaming.complete(id(null, 40, null), registered)
        assertEquals(registered.nodeId, whole.nodeId)
        assertEquals(700, whole.areaCode)
        assertEquals("n78", whole.band?.shortName)
        val other = id(null, 41, 636_000)
        assertEquals(other, NrNaming.complete(other, registered))
        assertEquals(other, NrNaming.complete(other, null))
    }
}
