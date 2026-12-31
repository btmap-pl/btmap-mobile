package pl.btmap.mobile.service

import pl.btmap.core.LiveState
import pl.btmap.core.location.Geo
import pl.btmap.core.model.Band
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.core.radio.Operators
import pl.btmap.mobile.settings.Settings
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.ui.text

/** What the ongoing notification shows; compared to skip identical updates. */
data class NotificationContent(val title: String, val text: String, val lines: List<String>, val header: String? = null)

/**
 * Builds the notification text: the data SIM in the title and text, every SIM as one line in the
 * expanded view. Signal is rounded to 5 dB so small jitter does not rebuild the notification.
 */
object NotificationText {

    fun from(state: LiveState, settings: Settings = Settings()): NotificationContent {
        // A SIM without a serving cell is still shown when the modem says why (emergency only, no SIM…).
        val sims = state.snapshot.sims.filter { it.primary != null || it.issues.isNotEmpty() }
        if (sims.isEmpty()) return NotificationContent("BTMap", tr("Brak zasięgu", "No service"), emptyList())
        val main = sims.firstOrNull { it.isDataSim } ?: sims.first()
        val title = summary(state, main, " · ")
        val text = details(state, main, settings)
        val showOthers = settings.notificationOtherSim && sims.size > 1
        val lines = if (showOthers) sims.map { "${summary(state, it, " ")} · ${details(state, it, settings)}" } else emptyList()
        // Header line (next to the app name): the other SIM at a glance, like "Play 4G 900".
        val header = if (!showOthers) "" else sims.filter { it !== main }.joinToString(" · ") { summary(state, it, " ") }
            .ifEmpty { null }
        return NotificationContent(title, text, lines, header)
    }

    /** "Plus · 4G+ · 1800 B3 + 900 B8", or "Plus · Emergency calls only" without a serving cell. */
    private fun summary(state: LiveState, sim: SimState, sep: String): String {
        if (sim.primary == null) {
            val issue = sim.issues.firstOrNull { it.kind.severe } ?: sim.issues.firstOrNull()
            return "${operator(sim)}$sep${issue?.text() ?: tr("brak zasięgu", "no service")}"
        }
        return "${operator(sim)}$sep${sim.mode.label}$sep${bands(state, sim)}"
    }

    private fun operator(sim: SimState) = Operators.displayName(sim.registeredPlmn, sim.networkOperatorName)

    /** "1800 B3 + 900 B8", "900 B8 + 5G 3500 n78". */
    private fun bands(state: LiveState, sim: SimState): String {
        val carriers = state.carriersOf(sim)
        if (carriers.isEmpty()) return sim.primary?.identity?.band?.let(::named) ?: "?"
        val primaryRat = carriers.first().rat
        // Carriers whose band is not known yet are left out ("1800 + ? + ?" says nothing);
        // an NSA leg still shows as "5G".
        return carriers.mapNotNull { label(it, primaryRat) }.joinToString(" + ").ifEmpty { "?" }
    }

    private fun label(c: Carrier, primaryRat: Rat): String? {
        val nsa = c.rat == Rat.NR && primaryRat != Rat.NR
        val band = c.band?.let(::named) ?: return if (nsa) "5G" else null
        return (if (nsa) "5G " else "") + band
    }

    /** "1800 B3"; 2G has no number. */
    private fun named(band: Band) = if (band.rat == Rat.GSM) band.label else "${band.label} ${band.shortName}"

    /** "eNB 141981:22", "gNB …", "RNC 1154:50875", "CI 43278". */
    private fun nodeText(rat: Rat, label: String) = when (rat) {
        Rat.NR -> "gNB $label"
        Rat.LTE -> "eNB $label"
        Rat.WCDMA -> "RNC $label"
        Rat.GSM -> "CI $label"
    }

    private fun details(state: LiveState, sim: SimState, settings: Settings): String {
        val primary = sim.primary ?: return sim.issues.drop(1).joinToString(" · ") { it.text() }
        val dbm = primary.signal.mainDbm?.let { (it / 5) * 5 }
        val station = state.stationOf(primary)
        val parts = mutableListOf<String>()
        // With a serving cell, what is still wrong (data off, data rejected…) comes first.
        sim.issues.forEach { parts += it.text() }
        if (settings.notificationSignal) dbm?.let { parts += "≈$it dBm" }
        if (!settings.notificationStation) {
            primary.identity.nodeLabel?.let { parts += nodeText(primary.rat, it) }
        } else if (station != null) {
            parts += station.address
            state.fix?.let { f ->
                val m = Geo.distanceMeters(f.lat, f.lng, station.lat, station.lng)
                // Rounded so moving a few metres does not rebuild the notification.
                parts += if (m >= 1000) "%.1f km".format(m / 1000.0) else "${(m / 50) * 50} m"
            }
        } else {
            primary.identity.nodeLabel?.let { parts += nodeText(primary.rat, it) }
        }
        return parts.joinToString(" · ")
    }
}
