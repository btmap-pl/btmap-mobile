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
    fun `ukrainian networks have names and colours`() {
        assertEquals(listOf("Kyivstar", "Vodafone UA", "lifecell"), Operators.networksOf("255").map { it.btmapName })
        // 3Mob rides on Vodafone, so its cells count as Vodafone's.
        assertEquals("Vodafone UA", Operators.byPlmn(pl.btmap.core.model.Plmn("255", "07"))?.btmapName)
        assertEquals("Kyivstar", Operators.byPlmn(pl.btmap.core.model.Plmn("255", "03"))?.displayName)
        assertEquals(listOf("Plus", "T-Mobile", "Orange", "Play"), Operators.networksOf(null).map { it.btmapName })
    }
}
