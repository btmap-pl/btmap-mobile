package pl.btmap.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.model.CarrierSource
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.FrequencyRange
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Bands
import pl.btmap.core.radio.CellMath

class CarrierResolverTest {

    private val plus = Plmn("260", "01")

    private fun lte(earfcn: Int, pci: Int, eci: Long?, role: CellRole, bw: Int? = null, rsrp: Int = -100): Cell {
        val split = eci?.let(CellMath::splitEci)
        return Cell(
            identity = CellIdentity(
                rat = Rat.LTE, plmn = if (eci != null) plus else null, cid = eci, nodeId = split?.first,
                localCellId = split?.second, areaCode = null, physicalId = pci, channel = earfcn,
                band = Bands.lte(earfcn), bandwidthKhz = bw,
            ),
            signal = CellSignal(rsrp = rsrp),
            role = role,
            taDistanceMeters = null,
            timestampNanos = 0,
        )
    }

    @Test
    fun `scell learned on the same eNB is matched by bandwidth`() {
        val dict = CellDictionary()
        // Earlier the phone camped on 15087:22, B3 EARFCN 1355, PCI 364, 20 MHz.
        dict.learn(plus, lte(1355, 364, 15087L * 256 + 22, CellRole.PRIMARY, bw = 20_000))

        val pcell = lte(3526, 3, 15087L * 256 + 12, CellRole.PRIMARY, bw = 5_000)
        val carriers = CarrierResolver.resolve(listOf(pcell), listOf(5_000, 20_000), plus, dict)

        assertEquals(2, carriers.size)
        assertEquals(8, carriers[0].band!!.number)
        assertEquals(3, carriers[1].band!!.number)
        assertEquals(1355, carriers[1].channel)
        assertEquals(20, carriers[1].bandwidthMhz)
        assertEquals(CarrierSource.LEARNED, carriers[1].source)
    }

    @Test
    fun `measured neighbour of the same eNB becomes the scell`() {
        val dict = CellDictionary()
        dict.learn(plus, lte(1355, 364, 15087L * 256 + 22, CellRole.PRIMARY, bw = 20_000))
        val pcell = lte(3526, 3, 15087L * 256 + 12, CellRole.PRIMARY, bw = 5_000)
        val neighbour = dict.enrich(plus, lte(1355, 364, null, CellRole.NEIGHBOUR, rsrp = -97))
        val other = lte(6300, 120, null, CellRole.NEIGHBOUR, rsrp = -80)

        val carriers = CarrierResolver.resolve(listOf(pcell, neighbour, other), listOf(5_000, 20_000), plus, dict)

        assertEquals(1355, carriers[1].channel)
        assertEquals(-97, carriers[1].cell!!.signal.rsrp)
    }

    @Test
    fun `unknown scell keeps its bandwidth`() {
        val pcell = lte(3526, 3, 15087L * 256 + 12, CellRole.PRIMARY, bw = 5_000)
        val carriers = CarrierResolver.resolve(listOf(pcell), listOf(5_000, 20_000), plus, CellDictionary())

        assertEquals(2, carriers.size)
        assertNull(carriers[1].band)
        assertEquals(20, carriers[1].bandwidthMhz)
        assertEquals(CarrierSource.UNKNOWN, carriers[1].source)
    }

    @Test
    fun `no aggregation gives only the pcell`() {
        val pcell = lte(3476, 325, 24144L * 256 + 50, CellRole.PRIMARY)
        val carriers = CarrierResolver.resolve(listOf(pcell), listOf(5_000), plus, CellDictionary())
        assertEquals(1, carriers.size)
        assertEquals(5, carriers[0].bandwidthMhz)
    }

    @Test
    fun `dictionary fills neighbour identity`() {
        val dict = CellDictionary()
        dict.learn(plus, lte(1355, 364, 15087L * 256 + 22, CellRole.PRIMARY, bw = 20_000))
        val n = dict.enrich(plus, lte(1355, 364, null, CellRole.NEIGHBOUR))
        assertEquals("15087:22", n.identity.nodeLabel)
        assertEquals(true, n.identity.learned)
    }

    @Test
    fun `bogus identity bandwidth never replaces a trusted one`() {
        val dict = CellDictionary()
        val eci = 15087L * 256 + 12
        dict.learn(plus, lte(3526, 3, eci, CellRole.PRIMARY, bw = 5_000), trustedBandwidth = true)
        dict.learn(plus, lte(3526, 3, eci, CellRole.PRIMARY, bw = 1_400))
        assertEquals(5_000, dict.lookup(plus, Rat.LTE, 3526, 3)!!.bandwidthKhz)
        dict.learn(plus, lte(3526, 3, eci, CellRole.PRIMARY, bw = 10_000), trustedBandwidth = true)
        assertEquals(10_000, dict.lookup(plus, Rat.LTE, 3526, 3)!!.bandwidthKhz)
    }

    private fun nr(arfcn: Int, pci: Int, role: CellRole) = Cell(
        identity = CellIdentity(
            rat = Rat.NR, plmn = null, cid = null, nodeId = null, localCellId = null, areaCode = null,
            physicalId = pci, channel = arfcn, band = Bands.nr(arfcn),
        ),
        signal = CellSignal(ssRsrp = -110),
        role = role,
        taDistanceMeters = null,
        timestampNanos = 0,
    )

    @Test
    fun `modem carriers are used as reported`() {
        val pcell = lte(1355, 94, 12646L * 256 + 12, CellRole.PRIMARY)
        val leg = nr(518910, 508, CellRole.SECONDARY)
        val modem = listOf(
            PhysicalChannel(true, Rat.LTE, 3, 1355, 94, 20_000, 1_820_500),
            PhysicalChannel(false, Rat.LTE, 8, 3526, 103, 5_000, 932_600),
            PhysicalChannel(false, Rat.NR, 41, 518910, 508, 40_000, 2_594_550),
        )
        val carriers = CarrierResolver.resolve(listOf(pcell, leg), listOf(20_000, 5_000, 40_000), plus, CellDictionary(), modem)
        assertEquals(listOf(3, 8, 41), carriers.map { it.band!!.number })
        assertEquals(listOf(20, 5, 40), carriers.map { it.bandwidthMhz })
        assertEquals(Rat.NR, carriers[2].rat)
        assertEquals(leg, carriers[2].cell)
        assertTrue(carriers.all { it.source == CarrierSource.REPORTED })
    }

    @Test
    fun `wide bandwidth goes to the nr leg, never to lte`() {
        val dict = CellDictionary()
        // B8 cell learned earlier on the same eNB must not be offered 40 MHz.
        dict.learn(plus, lte(3526, 103, 12646L * 256 + 2, CellRole.PRIMARY, bw = 5_000), trustedBandwidth = true)
        val pcell = lte(1355, 94, 12646L * 256 + 12, CellRole.PRIMARY, bw = 20_000)
        val leg = nr(518910, 508, CellRole.SECONDARY)
        val carriers = CarrierResolver.resolve(listOf(pcell, leg), listOf(20_000, 40_000), plus, dict)
        assertEquals(2, carriers.size)
        assertEquals(Rat.NR, carriers[1].rat)
        assertEquals(40, carriers[1].bandwidthMhz)
    }

    @Test
    fun `implausible bandwidth stays unknown`() {
        val dict = CellDictionary()
        dict.learn(plus, lte(3526, 103, 12646L * 256 + 2, CellRole.PRIMARY, bw = 5_000), trustedBandwidth = true)
        val pcell = lte(1355, 94, 12646L * 256 + 12, CellRole.PRIMARY, bw = 20_000)
        val carriers = CarrierResolver.resolve(listOf(pcell), listOf(20_000, 15_000), plus, dict)
        assertEquals(CarrierSource.UNKNOWN, carriers[1].source)
    }

    @Test
    fun `repeated and surplus scells are cut to the reported bandwidths`() {
        // lifecell, Samsung: PCell B7 10 MHz, bandwidths 10 + 15 + 15, and the modem lists B8 three times
        // (once on the PCell's channel), B7 and B1 twice each as secondary serving cells.
        val pcell = lte(3150, 48, 802038L * 256 + 13, CellRole.PRIMARY)
        val scells = listOf(
            lte(3725, 101, null, CellRole.SECONDARY), lte(3725, 101, null, CellRole.SECONDARY), lte(3150, 48, null, CellRole.SECONDARY),
            lte(2850, 202, null, CellRole.SECONDARY), lte(2850, 202, null, CellRole.SECONDARY),
            lte(100, 303, null, CellRole.SECONDARY), lte(100, 303, null, CellRole.SECONDARY),
        )
        val carriers = CarrierResolver.resolve(listOf(pcell) + scells, listOf(10_000, 15_000, 15_000), plus, CellDictionary())

        assertEquals(3, carriers.size)
        assertEquals(listOf(3150, 2850, 100), carriers.map { it.channel })
        assertEquals(listOf(10, 15, 15), carriers.map { it.bandwidthMhz })
        assertTrue(carriers.none { it.band?.number == 8 && (it.bandwidthKhz ?: 0) > 10_000 })
    }

    /** Galaxy A22 5G: carriers without band and channel, as in PhysicalChannelsTest. */
    private fun a22(pci: Int, bw: Int, range: FrequencyRange, rat: Rat = Rat.LTE, primary: Boolean = false) =
        PhysicalChannel(primary, rat, null, null, pci, bw, null, range)

    @Test
    fun `a22 carrier gets the band of the cell the modem measures with its pci`() {
        // As read from the phone: PCell B8, SCell PCI 353 with 15 MHz, measured on EARFCN 75.
        val pcell = lte(3764, 167, 280285L * 256 + 181, CellRole.PRIMARY)
        val modem = listOf(a22(167, 5_000, FrequencyRange.LOW, primary = true), a22(353, 15_000, FrequencyRange.MID))
        val dict = CellDictionary()
        val cells = listOf(pcell, lte(75, 353, null, CellRole.NEIGHBOUR), lte(1725, 449, null, CellRole.NEIGHBOUR))
        val scell = CarrierResolver.resolve(cells, emptyList(), plus, dict, modem)[1]
        assertEquals(1, scell.band!!.number)
        assertEquals(75, scell.channel)
        assertEquals(CarrierSource.REPORTED, scell.source)
        // Not measured in this sample: measured a moment ago, or seen earlier on this eNB.
        assertEquals(1, CarrierResolver.resolve(listOf(pcell), emptyList(), plus, CellDictionary(), modem, listOf(cells[1].identity))[1].band!!.number)
        assertEquals(1, CarrierResolver.resolve(listOf(pcell), emptyList(), plus, dict, modem)[1].band!!.number)
    }

    @Test
    fun `a cell that does not fit the range or bandwidth is not the carrier`() {
        val pcell = lte(3764, 167, 280285L * 256 + 181, CellRole.PRIMARY)
        val modem = listOf(a22(167, 5_000, FrequencyRange.LOW, primary = true), a22(353, 15_000, FrequencyRange.MID))
        val scell = CarrierResolver.resolve(listOf(pcell, lte(6300, 353, null, CellRole.NEIGHBOUR)), emptyList(), plus, CellDictionary(), modem)[1]
        assertNull(scell.band)
        assertEquals(FrequencyRange.MID, scell.range)
    }

    @Test
    fun `without a measurement the carriers known on the eNB are used, marked as an estimate`() {
        val dict = CellDictionary()
        dict.learn(plus, lte(1355, 364, 15087L * 256 + 22, CellRole.PRIMARY, bw = 20_000))
        val pcell = lte(3526, 3, 15087L * 256 + 12, CellRole.PRIMARY, bw = 5_000)
        val modem = listOf(a22(3, 5_000, FrequencyRange.LOW, primary = true), a22(365, 20_000, FrequencyRange.MID))
        val scell = CarrierResolver.resolve(listOf(pcell), listOf(5_000, 20_000), plus, dict, modem)[1]
        assertEquals(3, scell.band!!.number)
        assertEquals(CarrierSource.LEARNED, scell.source)
    }

    @Test
    fun `the same pci on several bands is told apart by the bandwidth known on the eNB`() {
        val dict = CellDictionary()
        dict.learn(plus, lte(1355, 3, 15087L * 256 + 22, CellRole.PRIMARY, bw = 20_000))
        val pcell = lte(3526, 3, 15087L * 256 + 12, CellRole.PRIMARY)
        val cells = listOf(pcell, lte(1355, 3, null, CellRole.NEIGHBOUR), lte(75, 3, null, CellRole.NEIGHBOUR))
        val modem = listOf(a22(3, 5_000, FrequencyRange.LOW, primary = true), a22(3, 20_000, FrequencyRange.MID), a22(3, 15_000, FrequencyRange.MID))
        val carriers = CarrierResolver.resolve(cells, emptyList(), plus, dict, modem)
        assertEquals(listOf(3, 1), carriers.drop(1).map { it.band?.number })
    }

    @Test
    fun `the 5G leg is the measured cell the modem names`() {
        val right = nr(640704, 55, CellRole.NEIGHBOUR)
        val samePci = nr(431070, 55, CellRole.NEIGHBOUR)
        val cells = listOf(samePci, right)
        fun leg(channel: Int?, pci: Int?, range: FrequencyRange?) = PhysicalChannel(false, Rat.NR, null, channel, pci, 100_000, null, range)
        assertEquals(right, CarrierResolver.measuredLeg(cells, leg(640704, 55, null)))
        assertNull(CarrierResolver.measuredLeg(cells, leg(640704, 56, null)))
        assertEquals(right, CarrierResolver.measuredLeg(cells, leg(null, 55, FrequencyRange.HIGH)))
        assertNull(CarrierResolver.measuredLeg(cells, leg(null, 55, null))) // two channels, cannot tell
        assertEquals(right, CarrierResolver.measuredLeg(listOf(right), null))
    }
}
