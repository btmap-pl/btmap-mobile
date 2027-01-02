package pl.btmap.core.api

import org.junit.Assert.assertEquals
import org.junit.Test

class TowerBandTest {
    private fun band(label: String) = TowerBand("LTE", label, null, null, null, false, null, null, null, null, null, null)

    @Test
    fun `a label is split into frequency and 3GPP band`() {
        val read = listOf("1800", "1800 (b3)", "2600 TDD (b41)", "3500 (n78 C-Band)", "B8", "b41", "n78", "GSM1800", "900 (GSM900)", "b66").associateWith { band(it).run { mhz to code } }
        assertEquals("1800" to null, read["1800"]) // a UKE entry
        assertEquals("1800" to "b3", read["1800 (b3)"])
        assertEquals("2600" to "b41", read["2600 TDD (b41)"])
        assertEquals("3500" to "n78", read["3500 (n78 C-Band)"])
        // Added in this app: the band alone.
        assertEquals("900" to "b8", read["B8"])
        assertEquals("2600" to "b41", read["b41"])
        assertEquals("3500" to "n78", read["n78"])
        assertEquals("1800" to null, read["GSM1800"])
        assertEquals("a band that is not in the list stays as written", "b66" to "b66", read["b66"])
        assertEquals("900" to null, read["900 (GSM900)"])
    }

    @Test
    fun `a band has the sign people use`() {
        fun sign(tech: String, label: String, channel: Int? = null) = TowerBand(tech, label, null, null, null, false, null, null, null, null, channel, null).sign
        assertEquals("B3", sign("LTE", "1800 (b3)"))
        assertEquals("B41", sign("LTE", "b41"))
        assertEquals("n78", sign("5G", "3500 (n78 C-Band)"))
        // A registry gives the frequency only, a cell its channel.
        assertEquals("B20", sign("LTE", "800"))
        assertEquals("n78", sign("5G", "3600"))
        assertEquals("the channel is more exact than the frequency", "B38", sign("LTE", "2600", 37900))
        assertEquals(null, sign("UMTS", "2100 (b1)"))
        assertEquals(null, sign("LTE", "?"))
    }
}
