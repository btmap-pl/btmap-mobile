package pl.btmap.mobile.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import pl.btmap.core.stations.DbOperators
import pl.btmap.core.stations.StationSource
import pl.btmap.mobile.BuildConfig
import pl.btmap.mobile.ui.theme.Design
import pl.btmap.mobile.ui.theme.ThemeMode
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.i18n.AppLanguage

/** User settings. The app always monitors in the background; only how often is a setting. */
data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Interface style. */
    val design: Design = Design.NOVA,
    /** Colours from the wallpaper (Material You, Android 12+); not in the classic look. */
    val dynamicColor: Boolean = false,
    /** How stations look on the map. */
    val markers: MarkerStyle = MarkerStyle(),
    /** UI language; SYSTEM follows the phone. */
    val language: AppLanguage = AppLanguage.SYSTEM,
    /** Cell refresh while the app is on screen. */
    val liveRefreshMs: Long = 2_000,
    /** In the background measure as often as on the screen, whatever it costs the battery. */
    val backgroundFull: Boolean = false,
    /** Rooted Snapdragon: how often the modem itself is asked for the signal on the Live screen, 0 = never. */
    val fineRefreshMs: Long = 500,
    val apiBaseUrl: String = BuildConfig.API_BASE_URL,
    val notificationSignal: Boolean = true,
    val notificationStation: Boolean = true,
    val notificationOtherSim: Boolean = true,
    /** The dynamic island: networks and bands around the camera while the app works. */
    val island: Boolean = false,
    /** SIM slot shown on the island, -1 = both. */
    val islandSim: Int = -1,
    /** Beside the network: the signal instead of the band. */
    val islandSignal: Boolean = false,
    /** The island says so for a moment when the band changes. */
    val islandFlash: Boolean = true,
    /** Band numbers (B3, n78) on the island instead of megahertz. */
    val islandNumbers: Boolean = false,
    /** The island under the status bar instead of around the camera, where the phone's own icons may be in the way. */
    val islandBelow: Boolean = false,
    /** The island as large as it was before beta 24. */
    val islandLarge: Boolean = false,
    /** Show neighbour cells on the Live screen. */
    val showNeighbours: Boolean = true,
    /** Measure MIMO and modulation while the Live screen is open and show them with the band. */
    val showMimo: Boolean = true,
    /** New look, two SIMs: the slot shown on the Live screen, -1 = both, null = the data SIM. */
    val liveSlot: Int? = null,
    /** Station database used for lookups. */
    val database: StationSource = StationSource.BTSEARCH,
    /** BTSearch: operators (MNC) to keep. */
    val btsearchMncs: Set<Int> = DbOperators.DEFAULT_MNCS,
    /** Days between automatic database downloads; 0 = only by hand. */
    val dbRefreshDays: Int = 7,
    /** Download the database only on Wi-Fi (BTSearch is a large file). */
    val dbWifiOnly: Boolean = true,
    /** Use Shizuku (once authorised there) to unlock modem access without a computer. */
    val shizukuEnabled: Boolean = false,
    /** Use root (su) instead of Shizuku for modem access on rooted phones. */
    val rootEnabled: Boolean = false,
    /** With root: modem figures (MCS, BLER, Mb/s) as a card on the Live screen. */
    val modemOnLive: Boolean = true,
    /** The risks of locking cells were read and taken. */
    val cellLockAccepted: Boolean = false,
    /** A cell lock comes off by itself when the phone loses service with it. */
    val cellLockRelease: Boolean = true,
    /** Record the route with GPS while the screen is off too (more battery, no gaps). */
    val routeScreenOff: Boolean = true,
    /** Sharing coverage measurements: null = not asked yet. */
    val coverageConsent: Boolean? = null,
    /** The server may remember where in its ~100 m square a measurement was, to about 10 m: null = not asked yet. */
    val coverageExact: Boolean? = null,
    /** Coverage uploads over mobile data (4G/5G) too, not only Wi-Fi. */
    val coverageMobileData: Boolean = true,
    /** Measurements within this radius of a trip start or a long stop are never sent (50–300 m). */
    val coveragePrivacyM: Int = 100,
    /** How often queued measurements are sent, in minutes (10 min – 1 h). */
    val coverageUploadMinutes: Int = 10,
    /** Send finished routes to the user's btmap.pl account (private there); off until turned on. */
    val routeUpload: Boolean = false,
    /** Only routes recorded after this time are sent: when the option was turned on, or 0 for all. */
    val routeUploadSince: Long = 0,
) {
    companion object {
        val REFRESH_OPTIONS = listOf(1_000L, 2_000L, 5_000L)
        val FINE_REFRESH_OPTIONS = listOf(0L, 1_000L, 500L, 250L)
        val PRIVACY_OPTIONS = listOf(50, 100, 200, 300)
        val UPLOAD_OPTIONS = listOf(10, 15, 30, 60)
        val DB_REFRESH_OPTIONS: List<Pair<Int, String>>
            get() = listOf(
                1 to tr("Codziennie", "Daily"), 7 to tr("Co tydzień", "Weekly"),
                30 to tr("Co miesiąc", "Monthly"), 0 to tr("Ręcznie", "Manual"),
            )
    }
}

/** Settings in SharedPreferences, exposed as a flow so the UI, core and notification follow changes. */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    init {
        migrateTheme(context)
        // The BTMap station source has no stations outside UKE yet; installs that never chose a
        // source deliberately move to BTSearch so stations and neighbours get names.
        if (!prefs.getBoolean("dbDefaultV2", false)) {
            if (_settings.value.database == StationSource.BTMAP) update { it.copy(database = StationSource.BTSEARCH) }
            prefs.edit().putBoolean("dbDefaultV2", true).apply()
        }
        // Until BTMap was public the app pointed at a local test server (127.0.0.1 over adb), so
        // coverage and station look-ups went nowhere on testers' phones. Those installs move to
        // the public server once; an address set by hand to anything else is kept.
        if (!prefs.getBoolean("apiPublicV1", false)) {
            val url = _settings.value.apiBaseUrl
            if (url.contains("127.0.0.1") || url.contains("localhost")) update { it.copy(apiBaseUrl = BuildConfig.API_BASE_URL) }
            prefs.edit().putBoolean("apiPublicV1", true).apply()
        }
    }

    fun update(change: (Settings) -> Settings) {
        _settings.update(change)
        write(_settings.value)
    }

    private fun read(): Settings {
        val d = Settings()
        return Settings(
            theme = runCatching { ThemeMode.valueOf(prefs.getString("theme", null)!!) }.getOrDefault(d.theme),
            // Up to beta.22 the choice was "designM3"; everyone starts with the new look, the others stay in Settings.
            design = runCatching { Design.valueOf(prefs.getString("design", null)!!) }.getOrDefault(d.design),
            dynamicColor = prefs.getBoolean("dynamicColor", d.dynamicColor),
            markers = MarkerStyle.read(prefs),
            language = runCatching { AppLanguage.valueOf(prefs.getString("language", null)!!) }.getOrDefault(d.language),
            liveRefreshMs = prefs.getLong("liveRefreshMs", d.liveRefreshMs),
            backgroundFull = prefs.getBoolean("backgroundFull", d.backgroundFull),
            fineRefreshMs = prefs.getLong("fineRefreshMs", d.fineRefreshMs),
            apiBaseUrl = prefs.getString("apiBaseUrl", null)?.takeIf { it.isNotBlank() } ?: d.apiBaseUrl,
            notificationSignal = prefs.getBoolean("notificationSignal", d.notificationSignal),
            notificationStation = prefs.getBoolean("notificationStation", d.notificationStation),
            notificationOtherSim = prefs.getBoolean("notificationOtherSim", d.notificationOtherSim),
            island = prefs.getBoolean("island", d.island),
            islandSim = prefs.getInt("islandSim", d.islandSim),
            islandSignal = prefs.getBoolean("islandSignal", d.islandSignal),
            islandFlash = prefs.getBoolean("islandFlash", d.islandFlash),
            islandNumbers = prefs.getBoolean("islandNumbers", d.islandNumbers),
            islandBelow = prefs.getBoolean("islandBelow", d.islandBelow),
            islandLarge = prefs.getBoolean("islandLarge", d.islandLarge),
            showNeighbours = prefs.getBoolean("showNeighbours", d.showNeighbours),
            showMimo = prefs.getBoolean("showMimo", d.showMimo),
            liveSlot = if (prefs.contains("liveSlot")) prefs.getInt("liveSlot", 0) else null,
            database = runCatching { StationSource.valueOf(prefs.getString("database", null)!!) }.getOrDefault(d.database),
            // Operators no longer offered (Nordisk, PKP PLK, PGE Systemy) are dropped from old settings.
            btsearchMncs = prefs.getStringSet("btsearchMncs", null)?.mapNotNull(String::toIntOrNull)
                ?.filter { mnc -> DbOperators.ALL.any { it.mnc == mnc } }?.toSet()?.ifEmpty { null } ?: d.btsearchMncs,
            dbRefreshDays = prefs.getInt("dbRefreshDays", d.dbRefreshDays),
            dbWifiOnly = prefs.getBoolean("dbWifiOnly", d.dbWifiOnly),
            shizukuEnabled = prefs.getBoolean("shizukuEnabled", d.shizukuEnabled),
            rootEnabled = prefs.getBoolean("rootEnabled", d.rootEnabled),
            modemOnLive = prefs.getBoolean("modemOnLive", d.modemOnLive),
            cellLockAccepted = prefs.getBoolean("cellLockAccepted", d.cellLockAccepted),
            cellLockRelease = prefs.getBoolean("cellLockRelease", d.cellLockRelease),
            routeScreenOff = prefs.getBoolean("routeScreenOff", d.routeScreenOff),
            coverageConsent = if (prefs.contains("coverageConsent")) prefs.getBoolean("coverageConsent", false) else null,
            coverageExact = if (prefs.contains("coverageExact")) prefs.getBoolean("coverageExact", false) else null,
            coverageMobileData = prefs.getBoolean("coverageMobileData", d.coverageMobileData),
            coveragePrivacyM = prefs.getInt("coveragePrivacyM", d.coveragePrivacyM).takeIf { it in Settings.PRIVACY_OPTIONS } ?: d.coveragePrivacyM,
            coverageUploadMinutes = prefs.getInt("coverageUploadMinutes", d.coverageUploadMinutes).takeIf { it in Settings.UPLOAD_OPTIONS } ?: d.coverageUploadMinutes,
            routeUpload = prefs.getBoolean("routeUpload", d.routeUpload),
            routeUploadSince = prefs.getLong("routeUploadSince", d.routeUploadSince),
        )
    }

    private fun write(s: Settings) {
        prefs.edit()
            .putString("theme", s.theme.name)
            .putString("language", s.language.name)
            .putString("design", s.design.name)
            .putBoolean("dynamicColor", s.dynamicColor)
            .also(s.markers::write)
            .putLong("liveRefreshMs", s.liveRefreshMs)
            .putBoolean("backgroundFull", s.backgroundFull)
            .putLong("fineRefreshMs", s.fineRefreshMs)
            .putString("apiBaseUrl", s.apiBaseUrl)
            .putBoolean("notificationSignal", s.notificationSignal)
            .putBoolean("notificationStation", s.notificationStation)
            .putBoolean("notificationOtherSim", s.notificationOtherSim)
            .putBoolean("island", s.island)
            .putInt("islandSim", s.islandSim)
            .putBoolean("islandSignal", s.islandSignal)
            .putBoolean("islandFlash", s.islandFlash)
            .putBoolean("islandNumbers", s.islandNumbers)
            .putBoolean("islandBelow", s.islandBelow)
            .putBoolean("islandLarge", s.islandLarge)
            .putBoolean("showNeighbours", s.showNeighbours)
            .putBoolean("showMimo", s.showMimo)
            .putString("database", s.database.name)
            .putStringSet("btsearchMncs", s.btsearchMncs.map(Int::toString).toSet())
            .putInt("dbRefreshDays", s.dbRefreshDays)
            .putBoolean("dbWifiOnly", s.dbWifiOnly)
            .putBoolean("shizukuEnabled", s.shizukuEnabled)
            .putBoolean("rootEnabled", s.rootEnabled)
            .putBoolean("modemOnLive", s.modemOnLive)
            .putBoolean("cellLockAccepted", s.cellLockAccepted)
            .putBoolean("cellLockRelease", s.cellLockRelease)
            .putBoolean("routeScreenOff", s.routeScreenOff)
            .putBoolean("coverageMobileData", s.coverageMobileData)
            .putInt("coveragePrivacyM", s.coveragePrivacyM)
            .putInt("coverageUploadMinutes", s.coverageUploadMinutes)
            .putBoolean("routeUpload", s.routeUpload)
            .putLong("routeUploadSince", s.routeUploadSince)
            .apply { if (s.liveSlot == null) remove("liveSlot") else putInt("liveSlot", s.liveSlot) }
            .apply { if (s.coverageConsent == null) remove("coverageConsent") else putBoolean("coverageConsent", s.coverageConsent) }
            .apply { if (s.coverageExact == null) remove("coverageExact") else putBoolean("coverageExact", s.coverageExact) }
            .apply()
    }

    /** The theme used to live in the "ui" preferences file. */
    private fun migrateTheme(context: Context) {
        val old = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        val theme = old.getString("theme", null) ?: return
        if (!prefs.contains("theme")) update { it.copy(theme = runCatching { ThemeMode.valueOf(theme) }.getOrDefault(it.theme)) }
        old.edit().remove("theme").apply()
    }
}
