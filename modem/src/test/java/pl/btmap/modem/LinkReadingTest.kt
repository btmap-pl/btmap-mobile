package pl.btmap.modem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.model.Band
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.CarrierSource
import pl.btmap.core.model.Rat
import pl.btmap.modem.qualcomm.DownlinkStats

class LinkReadingTest {

    private fun carrier(band: Int, primary: Boolean, pci: Int? = 150, rat: Rat = Rat.LTE) = Carrier(
        rat, primary, Band(rat, band, "$band", null), channel = band * 100, physicalId = pci,
        bandwidthKhz = 20_000, source = CarrierSource.REPORTED, cell = null,
    )

    private fun mimo(index: Int, layers: Map<Int, Double>, modulation: Map<Int, Double>) = LinkUse(Rat.LTE, index, 500, layers, modulation)

    @Test fun showsTheHighestModeThatIsReallyUsed() {
        assertEquals(2, LinkReading.used(mapOf(1 to 0.71, 2 to 0.29)))
        assertEquals(1, LinkReading.used(mapOf(1 to 0.96, 2 to 0.04)))
        assertEquals(8, LinkReading.used(mapOf(2 to 0.1, 6 to 0.3, 8 to 0.6)))
        assertNull(LinkReading.used(emptyMap()))
    }

    @Test fun labels() {
        val r = LinkReading(Rat.LTE, carrier(3, true).band!!, 150, layers = 4, bitsPerSymbol = 8, at = 0)
        assertEquals("4×4", r.mimoLabel)
        assertEquals(
            listOf("QPSK", "16QAM", "64QAM", "256QAM", "1024QAM"),
            listOf(2, 4, 6, 8, 10).map { r.copy(bitsPerSymbol = it).modulationLabel },
        )
    }

    @Test fun belongsToTheCarrierItWasMeasuredOn() {
        val now = listOf(carrier(3, true), carrier(8, false, pci = 12))
        val r = LinkReading.of(mimo(1, mapOf(2 to 1.0), mapOf(6 to 1.0)), now, now, at = 1_000)!!
        assertEquals(8, r.band.number)
        assertTrue(r.isFor(carrier(8, false, pci = 12), 2_000))
        // The phone may move the SCell to the first place: the band stays the same carrier.
        assertTrue(r.isFor(carrier(8, true, pci = 12), 2_000))
        assertFalse(r.isFor(carrier(3, true), 2_000))
        assertFalse("another cell on this band", r.isFor(carrier(8, false, pci = 13), 2_000))
        assertFalse("too old", r.isFor(carrier(8, false, pci = 12), 1_000 + LinkReading.MAX_AGE_MS + 1))
    }

    @Test fun nothingWhenTheCellChangedMeanwhile() {
        val m = mimo(0, mapOf(2 to 1.0), mapOf(6 to 1.0))
        assertNull(LinkReading.of(m, listOf(carrier(3, true)), listOf(carrier(3, true, pci = 7)), 0))
        assertNull(LinkReading.of(m, listOf(carrier(3, true)), listOf(carrier(8, true)), 0))
    }

    @Test fun qualcommLogNamesNoCarrier() {
        val stats = DownlinkStats(
            mbps = 1.0, bler = 0.0, mcsAvg = 20.0, mcsLast = 20, rbsAvg = 50.0, rbsMax = 100,
            modulation = mapOf(2 to 0.0, 4 to 0.0, 6 to 0.3, 8 to 0.7), layersAvg = 2.0, layersMax = 4,
            layers = mapOf(1 to 0.0, 2 to 0.75, 3 to 0.0, 4 to 0.25), retransmissions = 0.0, blocksPerSecond = 100.0,
        )
        val one = LinkReading.of(stats, Rat.LTE, listOf(carrier(3, true), carrier(78, false, rat = Rat.NR)), 5)!!
        assertEquals("4×4" to "256QAM", one.mimoLabel to one.modulationLabel)
        assertEquals(20, one.mcs)
        assertNull(LinkReading.of(stats, Rat.LTE, listOf(carrier(3, true), carrier(8, false)), 5))
    }

    @Test fun newReadingsReplaceThoseOfTheSameBand() {
        fun r(band: Int, layers: Int, at: Long) = LinkReading(Rat.LTE, Band(Rat.LTE, band, "$band", null), 1, layers, 6, at)
        val merged = LinkReading.merge(listOf(r(3, 2, 100), r(8, 1, 100), r(1, 1, -LinkReading.MAX_AGE_MS)), listOf(r(3, 4, 200)), 200)
        assertEquals(listOf(3 to 4, 8 to 1), merged.map { it.band.number to it.layers })
    }

    @Test fun theModemNamesTheCell() {
        // With three carriers their order does not tell which is which; the channel and PCI do.
        val three = listOf(carrier(3, true), carrier(8, false), carrier(1, false))
        val use = mimo(2, mapOf(2 to 1.0), mapOf(6 to 1.0))
        assertNull(LinkReading.of(use, three, three, 0))
        val named = LinkReading.of(use.copy(channel = 3500, physicalId = 77, errors = 0.004, uplinkModulation = mapOf(2 to 0.7, 4 to 0.3)), three, three, 0)!!
        assertEquals(8 to 77, named.band.number to named.physicalId)
        assertEquals("<1%", named.errorsLabel)
        assertEquals("5%", named.copy(errors = 0.054).errorsLabel)
        assertEquals("0%", named.copy(errors = 0.0).errorsLabel)
        assertEquals("16QAM", named.uplinkLabel)
    }
}
