package pl.btmap.modem.qualcomm

/**
 * Decides whether a lock may stay. A new lock is on trial until the phone has had service for
 * [STEADY_MS] in a row; without that it is taken off after [TRIAL_MS]. A lock that passed is taken off
 * when service is gone for [LOST_MS], if the user wants that.
 */
class LockWatch(private val since: Long, passed: Boolean = false) {
    enum class Verdict { WAIT, KEEP, UNLOCK }

    /** The lock is no longer on trial. */
    var passed = passed
        private set
    private var serviceSince: Long? = null
    private var lostSince: Long? = null

    /**
     * [service]: null when the phone does not say, which changes nothing. [radioOff]: airplane mode,
     * where there is no service with or without a lock.
     */
    fun look(now: Long, service: Boolean?, radioOff: Boolean, releaseWhenLost: Boolean): Verdict {
        if (service == true) {
            lostSince = null
            val from = serviceSince ?: now.also { serviceSince = it }
            if (!passed && now - from >= STEADY_MS) {
                passed = true
                return Verdict.KEEP
            }
        } else if (service == false) serviceSince = null
        if (!passed) return if (now - since >= TRIAL_MS && serviceSince == null) Verdict.UNLOCK else Verdict.WAIT
        if (service != false || radioOff) {
            if (radioOff) lostSince = null
            return Verdict.WAIT
        }
        val from = lostSince ?: now.also { lostSince = it }
        return if (releaseWhenLost && now - from >= LOST_MS) Verdict.UNLOCK else Verdict.WAIT
    }

    companion object {
        const val TRIAL_MS = 60_000L
        const val STEADY_MS = 8_000L
        const val LOST_MS = 60_000L

        /** The script takes the lock off by itself after this long; longer than the trial with its last steady seconds and airplane mode. */
        const val GUARD_S = 120
    }
}
