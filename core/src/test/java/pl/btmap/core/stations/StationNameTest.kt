package pl.btmap.core.stations

import org.junit.Assert.assertEquals
import org.junit.Test

class StationNameTest {
    private fun check(address: String, title: String, town: String?) = assertEquals(address, StationName(title, town), StationName.of(address))

    @Test fun `street becomes the name and the town goes under it`() {
        check("Cigacice - gm. Sulechów, ul. Kolejowa 4 - wieża kratowa Cellnex / Plus", "Kolejowa 4", "Cigacice")
        check("Warszawa, Testowa 1", "Testowa 1", "Warszawa")
        check("Łódź, al. Piłsudskiego 12a - budynek biurowy", "Al. Piłsudskiego 12a", "Łódź")
        check("Kraków, Długa 5, dach budynku", "Długa 5", "Kraków")
        check("Львів, вул. Шевченка 111", "Шевченка 111", "Львів")
    }

    @Test fun `without a street the town is the name`() {
        check("Rasztów - gm. Klembów, maszt Cellnex / Towerlink na terenie Bazy Paliw nr 5 OLPP", "Rasztów", null)
        check("Warszawa", "Warszawa", null)
        check("Stacja testowa", "Stacja testowa", null)
        check("MM, Satu Test", "MM", null)
    }

    @Test fun `an odd address is shown as it is`() {
        check("", "", null)
        check(", ul. Długa 1", ", ul. Długa 1", null)
    }
}
