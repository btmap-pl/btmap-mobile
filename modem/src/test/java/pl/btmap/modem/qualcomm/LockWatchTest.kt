package pl.btmap.modem.qualcomm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.modem.qualcomm.LockWatch.Verdict

class LockWatchTest {
    private fun LockWatch.at(second: Int, service: Boolean?, radioOff: Boolean = false, release: Boolean = true) = look(second * 1000L, service, radioOff, release)

    @Test fun staysOnceTheServiceIsSteady() {
        val w = LockWatch(0)
        assertEquals(Verdict.WAIT, w.at(2, false))
        assertEquals(Verdict.WAIT, w.at(10, true))
        assertEquals(Verdict.WAIT, w.at(16, true))
        assertEquals(Verdict.KEEP, w.at(18, true))
        assertEquals(Verdict.WAIT, w.at(20, true))
    }

    @Test fun aMomentOfServiceIsNotEnough() {
        val w = LockWatch(0)
        w.at(10, true)
        w.at(14, false)
        assertEquals(Verdict.WAIT, w.at(20, true))
        assertEquals(Verdict.WAIT, w.at(22, false))
        assertEquals(Verdict.UNLOCK, w.at(60, false))
    }

    @Test fun withoutServiceTheTrialEnds() {
        val w = LockWatch(0)
        assertEquals(Verdict.WAIT, w.at(59, false))
        assertEquals(Verdict.UNLOCK, w.at(60, false))
        // Also when the phone never says, in airplane mode, and whatever is set for later.
        assertEquals(Verdict.UNLOCK, LockWatch(0).at(60, null))
        assertEquals(Verdict.UNLOCK, LockWatch(0).at(60, false, radioOff = true, release = false))
    }

    @Test fun serviceAtTheEndOfTheTrialGetsItsFewSeconds() {
        val w = LockWatch(0)
        assertEquals(Verdict.WAIT, w.at(58, true))
        assertEquals(Verdict.WAIT, w.at(62, true))
        assertEquals(Verdict.KEEP, w.at(66, true))
        assertTrue(LockWatch.GUARD_S * 1000 > LockWatch.TRIAL_MS + LockWatch.STEADY_MS + 30_000)
    }

    @Test fun laterItIsReleasedAfterAMinuteWithoutService() {
        val w = LockWatch(0, passed = true)
        assertEquals(Verdict.WAIT, w.at(100, false))
        assertEquals(Verdict.WAIT, w.at(140, true))
        assertEquals(Verdict.WAIT, w.at(150, false))
        assertEquals(Verdict.WAIT, w.at(180, null))
        assertEquals(Verdict.WAIT, w.at(209, false))
        assertEquals(Verdict.UNLOCK, w.at(210, false))
    }

    @Test fun notInAirplaneModeNorWhenSwitchedOff() {
        val w = LockWatch(0, passed = true)
        w.at(100, false)
        assertEquals(Verdict.WAIT, w.at(170, false, radioOff = true))
        assertEquals(Verdict.WAIT, w.at(180, false))
        assertEquals(Verdict.UNLOCK, w.at(240, false))
        val off = LockWatch(0, passed = true)
        off.at(100, false, release = false)
        assertEquals(Verdict.WAIT, off.at(900, false, release = false))
    }
}
