package pl.btmap.core.location

import kotlin.math.abs
import pl.btmap.core.model.NetworkSnapshot
import pl.btmap.core.radio.Countries

/** Why GPS is not believed now. */
enum class GpsTrouble {
    /** It shows another country than the network's. */
    COUNTRY,
    /** It shows a place the phone could not have reached, or one the network and Wi-Fi deny. */
    PLACE,
}

/**
 * Tells false positions from true ones. Where GPS is jammed (Ukraine, the Baltic) phones are made to
 * believe they are somewhere else, and two things give that away:
 *
 * - **The country.** Testers near Kyiv saw themselves in Lima, and btmap.pl turned their measurements
 *   down. A phone cannot be on a Ukrainian network in Peru, so the network it is camped on decides.
 * - **The way there.** Within the country a false position shows as a jump, for example from Kyiv to
 *   Crimea in a second. The position from the network and Wi-Fi then tells which place is the true one.
 *   Without it the place known first is kept until the phone could have travelled to the new one.
 */
class PositionCheck(private val clock: () -> Long = System::currentTimeMillis) {
    /** Countries (MCC) of the networks the SIMs are on, and when they were last seen. */
    @Volatile private var networks: Set<String> = emptySet()
    @Volatile private var seenAt = 0L

    /** Last believed GPS position, and whether the network and Wi-Fi have agreed with GPS since it was first believed. */
    private var trusted: GeoFix? = null
    private var confirmed = false
    /** Last position from the network and Wi-Fi. */
    private var network: GeoFix? = null

    /** What is wrong with GPS now; null when it is believed. */
    @Volatile var trouble: GpsTrouble? = null
        private set

    /** GPS now says a place the phone cannot be at. */
    val gpsFalse: Boolean get() = trouble != null

    /** Only SIMs camped on a cell count: with Wi-Fi calling the home network shows up anywhere in the world. */
    @Synchronized
    fun onNetworks(snapshot: NetworkSnapshot) {
        val now = snapshot.sims.mapNotNull { sim -> sim.primary?.let { it.identity.plmn?.mcc ?: sim.registeredPlmn?.mcc } }.toSet()
        if (now.isEmpty()) return
        // Other countries than before: the phone may have flown there, so the way from the old place says nothing.
        if (networks.isNotEmpty() && now.none { it in networks }) forget()
        networks = now
        seenAt = clock()
    }

    /** Whether the phone can be in the country of this place. Unknown networks, or none for a while, rule nothing out. */
    fun possible(lat: Double, lng: Double): Boolean {
        if (clock() - seenAt > HOLD_MS) return true
        val answers = networks.map { Countries.fits(it, lat, lng) }
        // Near a border the SIMs may be on networks of two countries: one that fits is enough.
        return answers.isEmpty() || answers.any { it != false }
    }

    /** [possible] for a position believed earlier, before the country of the network was known. */
    @Synchronized
    fun recheck(fix: GeoFix): Boolean = possible(fix.lat, fix.lng).also { ok -> if (!ok && fix.provider == GPS) trouble = GpsTrouble.COUNTRY }

    /** Whether a reported position can be true; also keeps track of whether GPS tells the truth. */
    @Synchronized
    fun accept(fix: GeoFix): Boolean {
        if (trusted?.let { possible(it.lat, it.lng) } == false) forget()
        val inCountry = possible(fix.lat, fix.lng)
        return when (fix.provider) {
            GPS -> {
                val ok = inCountry && believable(fix)
                trouble = when { ok -> null; inCountry -> GpsTrouble.PLACE; else -> GpsTrouble.COUNTRY }
                if (ok) {
                    if (witness(fix)?.let { agree(it, fix) } == true) confirmed = true
                    if (replaces(trusted, fix)) trusted = fix
                }
                ok
            }
            NETWORK -> inCountry.also { if (it) onNetworkPosition(fix) }
            // Put together by the system, possibly from a false GPS.
            else -> inCountry && believable(fix)
        }
    }

    private fun onNetworkPosition(fix: GeoFix) {
        if (replaces(network, fix)) network = fix
        val gps = trusted ?: return
        // Recording began while GPS was already jammed: nothing but GPS itself has ever spoken for its place.
        if (!confirmed && isWitness(fix) && !agree(fix, gps)) {
            forget()
            trouble = GpsTrouble.PLACE
        }
    }

    /** Remembered positions can arrive after newer ones. One from the future means that the phone's clock was set back. */
    private fun replaces(old: GeoFix?, fix: GeoFix) = old == null || old.timeMillis <= fix.timeMillis || old.timeMillis > clock()

    private fun believable(fix: GeoFix): Boolean {
        val before = trusted
        val reached = before == null || reachable(before, fix)
        // GPS simply goes on: nothing to ask the network about.
        if (before != null && reached && between(before, fix) <= GOES_ON_MS) return true
        val witness = witness(fix) ?: return reached
        if (agree(witness, fix)) return reached || distance(witness, fix) < distance(witness, before!!)
        // They disagree. A phone is likelier to be near its last known place, so the network can be the wrong one.
        return before != null && reached && distance(before, fix) < distance(before, witness)
    }

    /** The network position to compare [fix] with, if there is one from about the same time. */
    private fun witness(fix: GeoFix): GeoFix? = network?.takeIf { isWitness(it) && between(it, fix) <= WITNESS_MS }

    private fun isWitness(fix: GeoFix) = (fix.accuracyMeters ?: Float.MAX_VALUE) <= WITNESS_ACCURACY_M

    /** Positions from cells alone can be many kilometres off, also by more than they admit; those from Wi-Fi are close. */
    private fun agree(witness: GeoFix, fix: GeoFix): Boolean {
        val accuracy = witness.accuracyMeters ?: return false
        val slack = (if (accuracy <= WIFI_ACCURACY_M) WIFI_SLACK_M else CELL_SLACK_M) + 3 * accuracy
        return distance(witness, fix) <= slack + travelled(witness, fix)
    }

    private fun reachable(from: GeoFix, to: GeoFix): Boolean =
        distance(from, to) <= GPS_SLACK_M + (from.accuracyMeters ?: 0f) + (to.accuracyMeters ?: 0f) + travelled(from, to)

    private fun between(a: GeoFix, b: GeoFix) = abs(a.timeMillis - b.timeMillis)
    private fun travelled(a: GeoFix, b: GeoFix) = between(a, b) / 1000.0 * TOP_SPEED_MS
    private fun distance(a: GeoFix, b: GeoFix) = Geo.distanceMeters(a.lat, a.lng, b.lat, b.lng)

    private fun forget() {
        trusted = null
        confirmed = false
    }

    private companion object {
        const val GPS = "gps"
        const val NETWORK = "network"
        /** Without service (a tunnel, a flight) the last network counts this long. */
        const val HOLD_MS = 10 * 60_000L
        /** 360 km/h: faster than any train that phones report from. */
        const val TOP_SPEED_MS = 100.0
        /** A first GPS fix, or one after a break, can be this far off. */
        const val GPS_SLACK_M = 2_000.0
        const val GOES_ON_MS = 60_000L
        const val WITNESS_MS = 5 * 60_000L
        const val WITNESS_ACCURACY_M = 10_000f
        const val WIFI_ACCURACY_M = 100f
        const val WIFI_SLACK_M = 3_000.0
        const val CELL_SLACK_M = 20_000.0
    }
}
