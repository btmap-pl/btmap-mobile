package pl.btmap.core.stations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.btmap.core.stations.NeighbourPicker.Candidate
import pl.btmap.core.stations.NeighbourPicker.pick

class NeighbourPickerTest {
    /** A station [km] north of the phone; [east] moves it to another mast at the same distance. */
    private fun at(name: String, km: Double, east: Double = 0.0) = Candidate(52.0 + km / 111.2, 21.0 + east, km, name)

    @Test
    fun `a single station is given however far it is`() {
        val far = pick(listOf(at("daleka", 100.0)), emptyList(), emptyList(), usualKm = 20.0)!!
        assertEquals("daleka", far.candidate.value)
        assertEquals(false, far.sure)
        assertEquals(true, pick(listOf(at("bliska", 3.0)), emptyList(), emptyList(), usualKm = 5.0)!!.sure)
        assertNull(pick(emptyList<Candidate<String>>(), emptyList(), emptyList(), 5.0))
    }

    @Test
    fun `the nearest wins and a close rival makes it uncertain`() {
        val clear = pick(listOf(at("A", 3.0), at("B", 30.0)), emptyList(), emptyList(), 12.0)!!
        assertEquals("A" to true, clear.candidate.value to clear.sure)
        val tie = pick(listOf(at("A", 9.0), at("B", 10.0)), emptyList(), emptyList(), 12.0)!!
        assertEquals("A" to false, tie.candidate.value to tie.sure)
    }

    @Test
    fun `a mast heard on several cells beats a slightly nearer coincidence`() {
        val own = listOf(at("przypadek", 8.0, east = 0.1), at("maszt", 11.0))
        val others = listOf(listOf(at("maszt", 11.0)), listOf(at("maszt", 11.0), at("inna", 40.0)))
        val choice = pick(own, others, emptyList(), 12.0)!!
        assertEquals("maszt" to true, choice.candidate.value to choice.sure)
        // The station the phone is connected to counts the same way.
        assertEquals("maszt", pick(own, emptyList(), listOf(at("maszt", 11.0).let { it.lat to it.lng }), 12.0)!!.candidate.value)
        // Two sectors of one mast are not rivals.
        assertEquals(true, pick(listOf(at("s1", 3.0), at("s2", 3.0)), emptyList(), emptyList(), 12.0)!!.sure)
    }
}
