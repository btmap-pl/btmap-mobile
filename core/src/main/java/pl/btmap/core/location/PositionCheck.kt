package pl.btmap.core.location

import pl.btmap.core.model.NetworkSnapshot
import pl.btmap.core.radio.Countries

/**
 * Tells false positions from true ones. Where GPS is jammed (Ukraine, the Baltic) phones are made to
 * believe they are in another country: testers near Kyiv saw themselves in Lima, and btmap.pl turned
 * their measurements down. A phone cannot be on a Ukrainian network in Peru, so the country of the
 * network it is camped on decides.
 */
class PositionCheck(private val clock: () -> Long = System::currentTimeMillis) {
    /** Countries (MCC) of the networks the SIMs are on, and when they were last seen. */
    @Volatile private var networks: Set<String> = emptySet()
    @Volatile private var seenAt = 0L

    /** GPS now says a place the phone cannot be at. */
    @Volatile var gpsFalse = false
        private set

    /** Only SIMs camped on a cell count: with Wi-Fi calling the home network shows up anywhere in the world. */
    fun onNetworks(snapshot: NetworkSnapshot) {
        val now = snapshot.sims.mapNotNull { sim -> sim.primary?.let { it.identity.plmn?.mcc ?: sim.registeredPlmn?.mcc } }.toSet()
        if (now.isEmpty()) return
        networks = now
        seenAt = clock()
    }

    /** Whether the phone can be at this place. Unknown networks, or none for a while, rule nothing out. */
    fun possible(lat: Double, lng: Double): Boolean {
        if (clock() - seenAt > HOLD_MS) return true
        val answers = networks.map { Countries.fits(it, lat, lng) }
        // Near a border the SIMs may be on networks of two countries: one that fits is enough.
        return answers.isEmpty() || answers.any { it != false }
    }

    /** [possible] for a reported position; also keeps track of whether GPS tells the truth. */
    fun accept(fix: GeoFix): Boolean = possible(fix.lat, fix.lng).also { ok ->
        if (fix.provider == GPS) gpsFalse = !ok
    }

    private companion object {
        const val GPS = "gps"
        /** Without service (a tunnel, a flight) the last network counts this long. */
        const val HOLD_MS = 10 * 60_000L
    }
}
