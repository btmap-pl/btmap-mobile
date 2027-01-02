package pl.btmap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerModeTest {
    @Test
    fun `the background saves the battery unless the user chose no limits`() {
        assertEquals(PowerMode.BACKGROUND, PowerMode.of(onScreen = false, screenOn = true, full = false))
        assertEquals(PowerMode.IDLE, PowerMode.of(onScreen = false, screenOn = false, full = false))
        assertEquals(PowerMode.FULL, PowerMode.of(onScreen = false, screenOn = true, full = true))
        assertEquals(PowerMode.FULL, PowerMode.of(onScreen = false, screenOn = false, full = true))
        // On the screen the choice changes nothing.
        assertEquals(PowerMode.LIVE, PowerMode.of(onScreen = true, screenOn = true, full = true))
        assertEquals(PowerMode.LIVE, PowerMode.of(onScreen = true, screenOn = true, full = false))
    }

    @Test
    fun `without limits measurements keep the pace of the screen`() {
        assertEquals(listOf(PowerMode.LIVE, PowerMode.FULL), PowerMode.entries.filter { it.atScreenPace })
        assertTrue(PowerMode.FULL.locationIntervalMs == PowerMode.LIVE.locationIntervalMs)
    }
}
