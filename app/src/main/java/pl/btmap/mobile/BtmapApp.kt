package pl.btmap.mobile

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pl.btmap.core.BtmapCore
import kotlinx.coroutines.withContext
import pl.btmap.core.stations.StationSource
import kotlinx.coroutines.flow.combine
import pl.btmap.mobile.settings.SettingsStore
import pl.btmap.mobile.tools.BandStore
import pl.btmap.mobile.tools.ModemMeter
import pl.btmap.mobile.tools.NetworkControl
import pl.btmap.mobile.tools.ShizukuBridge
import pl.btmap.mobile.work.CoverageUploadWorker
import pl.btmap.mobile.work.DatabaseWorker
import pl.btmap.mobile.i18n.Lang

class BtmapApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        Lang.apply(settings.settings.value.language)
        scope.launch { settings.settings.map { it.language }.distinctUntilChanged().collect(Lang::apply) }
    }

    /** Online, and on Wi-Fi (an unmetered network) unless uploads over mobile data are allowed. */
    private fun canUpload(mobileData: Boolean): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        if (!caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        return mobileData || caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    val settings: SettingsStore by lazy { SettingsStore(this) }
    /** The btmap.pl account: Google sign-in, comments, photos and submissions. */
    val account: pl.btmap.core.api.BtmapAccount by lazy {
        pl.btmap.core.api.BtmapAccount({ settings.settings.value.apiBaseUrl }, pl.btmap.mobile.account.PrefsSessionStore(this))
    }
    val shizuku: ShizukuBridge by lazy { ShizukuBridge(this) }
    val bands: BandStore by lazy { BandStore(this, core, scope) }
    val network: NetworkControl by lazy { NetworkControl(this, shizuku, core) }
    /** Holding a rooted Qualcomm phone to chosen cells. */
    val cellLock: pl.btmap.mobile.tools.CellLockControl by lazy {
        pl.btmap.mobile.tools.CellLockControl(this, core, scope) { settings.settings.value.cellLockRelease }
    }
    val core: BtmapCore by lazy {
        BtmapCore(this, settings.settings.value.apiBaseUrl, modemCells = ModemMeter::cellsOf, servingNr = ::servingNr).also(::applySettings)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Keeps the core in sync with settings that affect it. */
    /** The modem's log does not name the SIM: 5G data belongs to the one used for data. */
    private fun servingNr(slot: Int) =
        if (slot == android.telephony.SubscriptionManager.getSlotIndex(android.telephony.SubscriptionManager.getDefaultDataSubscriptionId())) pl.btmap.mobile.tools.DiagLive.servingNr() else emptyList()

    private fun applySettings(core: BtmapCore) {
        // Coverage uploads from the running app (MIUI often holds back background jobs), at the
        // interval chosen in the settings, over mobile data only when that is allowed.
        scope.launch {
            delay(5_000)
            var lastUpload = 0L
            while (true) {
                val s = settings.settings.value
                val due = System.currentTimeMillis() - lastUpload >= s.coverageUploadMinutes * 60_000L
                val coverageDue = s.coverageConsent == true && core.coverage.pending > 0
                if (due && (coverageDue || s.routeUpload) && canUpload(s.coverageMobileData)) {
                    core.coverage.privacyRadiusM = s.coveragePrivacyM
                    core.coverage.exactPlaces = s.coverageExact == true
                    if (coverageDue) {
                        val sent = runCatching { core.coverage.upload(s.apiBaseUrl, account.rankingSession) }.getOrDefault(0)
                        core.coverageUploaded(sent)
                    }
                    if (s.routeUpload) runCatching { core.routes.upload(account, s.routeUploadSince, s.coveragePrivacyM) }
                    lastUpload = System.currentTimeMillis()
                }
                delay(60_000)
            }
        }
        scope.launch {
            settings.settings.map { it.coveragePrivacyM }.distinctUntilChanged().collect { core.coverage.privacyRadiusM = it }
        }
        scope.launch {
            settings.settings.map { it.coverageExact == true }.distinctUntilChanged().collect { core.coverage.exactPlaces = it }
        }
        // The background job follows the interval and the mobile data choice.
        scope.launch {
            settings.settings.map { Triple(it.coverageConsent == true || it.routeUpload, it.coverageUploadMinutes, it.coverageMobileData) }
                .distinctUntilChanged()
                .collect { (on, minutes, mobileData) -> CoverageUploadWorker.schedule(this@BtmapApp, on, minutes, mobileData) }
        }
        // Coverage map: record and upload only with the user's consent.
        scope.launch {
            settings.settings.map { it.coverageConsent == true }.distinctUntilChanged().collect { on ->
                core.coverageEnabled = on
                if (on) CoverageUploadWorker.runNow(this@BtmapApp, settings.settings.value.coverageMobileData)
                if (!on) withContext(Dispatchers.IO) { core.coverage.clear() }
            }
        }
        // Turned on (or older routes asked for too): send without waiting for the next round.
        scope.launch {
            settings.settings.map { it.routeUpload to it.routeUploadSince }.distinctUntilChanged().collect { (on, _) ->
                if (on) CoverageUploadWorker.runNow(this@BtmapApp, settings.settings.value.coverageMobileData)
            }
        }
        // Start collecting the bands the modem reports.
        scope.launch { bands }
        scope.launch {
            settings.settings.map { it.liveRefreshMs }.distinctUntilChanged().collect(core::setLiveRefreshMs)
        }
        scope.launch {
            settings.settings.map { it.routeScreenOff }.distinctUntilChanged().collect(core::setRouteGps)
        }
        scope.launch {
            settings.settings.map { it.apiBaseUrl }.distinctUntilChanged().collect(core::setApiBaseUrl)
        }
        scope.launch {
            settings.settings.map { it.database }.distinctUntilChanged().collect { source ->
                core.stations.setSource(source)
                // Fetch right away only what is missing or outdated; fresh operators are never re-downloaded.
                val s = settings.settings.value
                val needed = withContext(Dispatchers.IO) {
                    when (source) {
                        StationSource.BTMAP -> false // read online from btmap.pl
                        StationSource.BTSEARCH -> core.stations.staleOperators(source, s.btsearchMncs, DatabaseWorker.maxAgeMs(s)).isNotEmpty()
                        StationSource.CUSTOM -> false
                    }
                }
                if (needed) DatabaseWorker.runNow(this@BtmapApp, s)
            }
        }
        // With Shizuku switched on and authorised, unlock modem access (DUMP) without a computer.
        scope.launch {
            combine(settings.settings.map { it.shizukuEnabled }.distinctUntilChanged(), shizuku.status, shizuku.rootActive) { on, st, root -> (on && st == ShizukuBridge.Status.READY) || root }
                .collect { privileged -> if (privileged) shizuku.grantDump() }
        }
        // Root (su) as the alternative to Shizuku: asked for once when switched on, and on each start.
        scope.launch {
            settings.settings.map { it.rootEnabled }.distinctUntilChanged().collect { on ->
                if (on) shizuku.enableRoot() else shizuku.disableRoot()
                if (on && shizuku.rootActive.value) cellLock.resume()
            }
        }
        scope.launch {
            settings.settings.map { Triple(it.dbRefreshDays, it.dbWifiOnly, it.database) }.distinctUntilChanged().collect {
                DatabaseWorker.schedule(this@BtmapApp, settings.settings.value)
            }
        }
    }
}
