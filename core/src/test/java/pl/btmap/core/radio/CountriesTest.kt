package pl.btmap.core.radio

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.btmap.core.radio.Countries.Country

class CountriesTest {
    @Test
    fun `border cities land in the right country`() {
        assertEquals(Country.UA, Countries.at(50.45, 30.52)) // Kyiv
        assertEquals(Country.UA, Countries.at(49.84, 24.03)) // Lviv, inside the Polish box
        assertEquals(Country.PL, Countries.at(50.05, 22.0)) // Rzeszów
        assertEquals(Country.PL, Countries.at(52.23, 21.01)) // Warsaw
        assertEquals(Country.UA, Countries.at(48.29, 25.94)) // Chernivtsi, inside the Romanian box
        assertEquals(Country.RO, Countries.at(47.66, 23.58)) // Baia Mare
        assertEquals(Country.UA, Countries.at(45.35, 28.84)) // Izmail
        assertEquals(Country.RO, Countries.at(45.18, 28.8)) // Tulcea
        assertEquals(null, Countries.at(48.85, 2.35)) // Paris
    }

    @Test
    fun `Egypt ends at its borders`() {
        for ((lat, lng) in listOf(30.04 to 31.24, 31.2 to 29.92, 27.91 to 34.33, 29.49 to 34.89, 24.09 to 32.9, 22.34 to 31.62, 29.2 to 25.52, 31.55 to 25.16))
            assertEquals("$lat $lng", Country.EG, Countries.at(lat, lng)) // Cairo, Alexandria, Sharm el-Sheikh, Taba, Aswan, Abu Simbel, Siwa, Sallum
        for ((lat, lng) in listOf(29.56 to 34.95, 29.53 to 35.0, 31.5 to 34.45, 30.88 to 34.42, 29.74 to 24.52, 27.35 to 35.69, 21.8 to 31.35))
            assertEquals("$lat $lng", null, Countries.at(lat, lng)) // Eilat, Aqaba, Gaza, Nitzana, Jaghbub, Duba, Wadi Halfa
        assertEquals(true, Countries.fits("602", 30.04, 31.24))
        assertEquals(false, Countries.fits("602", 52.23, 21.01))
    }

    @Test
    fun `egyptian networks have names of their own`() {
        assertEquals(listOf("Vodafone EG", "Orange EG", "Etisalat EG", "WE"), Operators.networksOf("602").map { it.btmapName })
        assertEquals("WE", Operators.byPlmn(pl.btmap.core.model.Plmn.parse("60204"))?.displayName)
        assertEquals(4, Operators.networksOf("602").map { it.color }.distinct().size)
    }

    @Test
    fun `ukrainian networks have names and colours`() {
        assertEquals(listOf("Kyivstar", "Vodafone UA", "lifecell"), Operators.networksOf("255").map { it.btmapName })
        // 3Mob rides on Vodafone, so its cells count as Vodafone's.
        assertEquals("Vodafone UA", Operators.byPlmn(pl.btmap.core.model.Plmn("255", "07"))?.btmapName)
        assertEquals("Kyivstar", Operators.byPlmn(pl.btmap.core.model.Plmn("255", "03"))?.displayName)
        assertEquals(listOf("Plus", "T-Mobile", "Orange", "Play"), Operators.networksOf(null).map { it.btmapName })
    }
}
