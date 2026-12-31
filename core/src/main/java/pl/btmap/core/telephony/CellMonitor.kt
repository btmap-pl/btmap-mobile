package pl.btmap.core.telephony

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.AccessNetworkConstants
import android.telephony.CellInfo
import android.telephony.CellSignalStrengthNr
import android.telephony.NetworkRegistrationInfo
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.NetworkMode
import pl.btmap.core.model.NetworkSnapshot
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.core.radio.Bands
import pl.btmap.core.radio.CellMath
import pl.btmap.core.radio.Operators
import java.util.concurrent.Executors

/**
 * Live view of every active SIM: serving and neighbour cells, signal, network mode and carrier
 * aggregation. Cell info is pushed by the modem through [TelephonyCallback] and additionally
 * requested every [refreshIntervalMs], because many modems only report changes lazily.
 *
 * Requires READ_PHONE_STATE and ACCESS_FINE_LOCATION; without them the flow emits SIM states
 * carrying an [SimState.error].
 */
class CellMonitor(
    context: Context,
    refreshIntervalMs: Long = 2_000,
    val dictionary: CellDictionary = CellDictionary(),
    /** Cells of a SIM slot read from the modem's log a moment ago; none on most phones. */
    private val modemCells: (Int) -> List<Cell> = { emptyList() },
    /** 5G carriers a SIM slot receives data on, from the modem's log; none on most phones. */
    private val servingNr: (Int) -> List<NrServing> = { emptyList() },
    /** Latest carrier configuration from the modem per SIM slot, when readable. */
    private val physicalChannels: () -> Map<Int, List<PhysicalChannel>>? = { null },
) {
    private val refreshInterval = MutableStateFlow(refreshIntervalMs)

    /** Changes how often fresh cell info is requested; takes effect immediately. */
    fun setRefreshInterval(ms: Long) {
        refreshInterval.value = ms
    }

    private val appContext = context.applicationContext
    private val telephony = appContext.getSystemService(TelephonyManager::class.java)
    private val subscriptions = appContext.getSystemService(SubscriptionManager::class.java)
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "btmap-cell-monitor") }

    fun hasPermissions(): Boolean = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Emits a fresh [NetworkSnapshot] whenever any SIM changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun snapshots(): Flow<NetworkSnapshot> =
        activeSubscriptions()
            .flatMapLatest { subs ->
                if (subs.isEmpty()) flowOf(NetworkSnapshot(emptyList(), System.currentTimeMillis()))
                else combine(subs.map(::simStates)) { states ->
                    NetworkSnapshot(states.sortedBy { it.slotIndex }, System.currentTimeMillis())
                }
            }
            .conflate()

    @SuppressLint("MissingPermission")
    private fun activeSubscriptions(): Flow<List<SubscriptionInfo>> = callbackFlow {
        fun current(): List<SubscriptionInfo> =
            if (!hasPermissions()) emptyList()
            else runCatching { subscriptions.activeSubscriptionInfoList.orEmpty() }.getOrDefault(emptyList())

        val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() {
                trySend(current())
            }
        }
        trySend(current())
        // Android 9-10 take the listener without an executor (it runs on this, the main, thread).
        if (android.os.Build.VERSION.SDK_INT >= 30) subscriptions.addOnSubscriptionsChangedListener(executor, listener)
        else @Suppress("DEPRECATION") subscriptions.addOnSubscriptionsChangedListener(listener)
        awaitClose { subscriptions.removeOnSubscriptionsChangedListener(listener) }
    }
        // Before Android 14 the listener's constructor creates a Handler on the current thread and
        // crashes on a thread without a Looper (seen on Samsung A22, Android 13): build it on main.
        .flowOn(kotlinx.coroutines.Dispatchers.Main)
        .distinctUntilChanged { a, b -> a.map { it.subscriptionId } == b.map { it.subscriptionId } }

    /** Raw inputs for one SIM, merged into a [SimState] on every change. */
    private class Inputs {
        var cellInfo: List<CellInfo> = emptyList()
        var signal: SignalStrength? = null
        /** TelephonyDisplayInfo.overrideNetworkType (Android 11+); null before. A plain number, so older systems never load the class. */
        var display: Int? = null
        var service: ServiceState? = null
        var error: String? = null
    }

    @SuppressLint("MissingPermission")
    private fun simStates(sub: SubscriptionInfo): Flow<SimState> = callbackFlow {
        val tm = telephony.createForSubscriptionId(sub.subscriptionId)
        val inputs = Inputs()
        val lock = Any()

        fun publish() {
            val state = synchronized(lock) { buildState(sub, tm, inputs) }
            trySend(state)
        }

        val onCellInfo: (List<CellInfo>) -> Unit = { synchronized(lock) { inputs.cellInfo = it }; publish() }
        val onSignal: (SignalStrength) -> Unit = { synchronized(lock) { inputs.signal = it }; publish() }
        val onDisplay: (Int) -> Unit = { synchronized(lock) { inputs.display = it }; publish() }
        val onService: (ServiceState) -> Unit = { synchronized(lock) { inputs.service = it }; publish() }

        // Android 12+: TelephonyCallback. Older: PhoneStateListener, which needs a Looper thread.
        val unregister: () -> Unit = try {
            if (android.os.Build.VERSION.SDK_INT >= 31) TelephonyListeners.registerCallback(tm, executor, onCellInfo, onSignal, onDisplay, onService)
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { TelephonyListeners.registerLegacy(tm, onCellInfo, onSignal, onService) }
        } catch (e: SecurityException) {
            synchronized(lock) { inputs.error = "Brak uprawnień: ${e.message}" }
            publish()
            ({})
        }

        val poller = launch {
            while (isActive) {
                try {
                    if (android.os.Build.VERSION.SDK_INT < 29) {
                        // No on-demand refresh before Android 10: read the last known cells.
                        val cells = tm.allCellInfo.orEmpty()
                        synchronized(lock) { inputs.cellInfo = cells; inputs.error = null }
                        publish()
                    } else tm.requestCellInfoUpdate(executor, object : TelephonyManager.CellInfoCallback() {
                        override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                            synchronized(lock) {
                                inputs.cellInfo = cellInfo.toList()
                                inputs.error = null
                            }
                            publish()
                        }

                        override fun onError(errorCode: Int, detail: Throwable?) {
                            synchronized(lock) { inputs.error = "Modem: błąd $errorCode" }
                            publish()
                        }
                    })
                } catch (e: SecurityException) {
                    synchronized(lock) { inputs.error = "Brak uprawnień: ${e.message}" }
                    publish()
                }
                // Sleep for the current interval, but wake early if it is shortened (app comes to front).
                val current = refreshInterval.value
                withTimeoutOrNull(current) { refreshInterval.first { it < current } }
            }
        }

        awaitClose {
            poller.cancel()
            runCatching { unregister() }
        }
    }.conflate()

    @SuppressLint("MissingPermission")
    private fun buildState(sub: SubscriptionInfo, tm: TelephonyManager, inputs: Inputs): SimState {
        val registeredPlmn = Plmn.parse(runCatching { tm.networkOperator }.getOrNull())
        val simPlmn = if (android.os.Build.VERSION.SDK_INT >= 29) Plmn.of(sub.mccString, sub.mncString)
        else @Suppress("DEPRECATION") Plmn.of(sub.mcc.toString().padStart(3, '0'), sub.mnc.toString().padStart(2, '0'))

        val bandwidths = inputs.service?.cellBandwidths?.filter { it > 0 }.orEmpty()
        val plmn = registeredPlmn ?: simPlmn
        val dataRat = inputs.service?.let(::dataRat)
        // ServiceState's first bandwidth is the PCell's. While it is empty (RRC transitions), use the
        // bandwidth learned for this cell; CellIdentity's own value is often bogus.
        // Roles fixed by the data registration first, so an NSA leg is never learned or shown as the PCell.
        val reported = inputs.cellInfo.mapNotNull(CellInfoParser::parse)
        val now = System.currentTimeMillis()
        if (dataRat != null) reported.firstOrNull { it.role == CellRole.PRIMARY && it.rat == dataRat }
            ?.let { lastAnchor[sub.simSlotIndex] = it to now }
        val anchor = lastAnchor[sub.simSlotIndex]?.takeIf { now - it.second <= ANCHOR_HOLD_MS }?.first
        val parsed = ServingRat.correct(reported, dataRat, anchor).map { cell ->
            if (cell.role != CellRole.PRIMARY) return@map cell
            val cell = withRegistrySignal(cell, inputs.signal)
            val id = cell.identity
            val bw = bandwidths.firstOrNull()
                ?: dictionary.bandwidthOf(plmn, id)
                ?: id.bandwidthKhz
            cell.copy(identity = id.copy(bandwidthKhz = bw))
        }
            .let { ModemCells.merge(it, modemCells(sub.simSlotIndex)) }
            .let { if (dataRat == Rat.NR) withRegistration(it, inputs) else it }
        parsed.filter(Cell::isServing).forEach {
            dictionary.learn(plmn, it, trustedBandwidth = it.role == CellRole.PRIMARY && bandwidths.isNotEmpty())
        }
        // The 5G leg as the modem configured it, when readable.
        val heard = if (dataRat == Rat.NR) emptyList() else servingNr(sub.simSlotIndex)
        val modem = physicalChannels()?.get(sub.simSlotIndex)?.let { NrNaming.channels(it, heard) }
        val leg5g = modem?.firstOrNull { !it.primary && it.rat == Rat.NR } ?: NrNaming.leg(heard)
        val enriched = parsed.map { if (it.isServing) it else dictionary.enrich(plmn, it) }
        val cells = (if (dataRat == Rat.NR) enriched else withNsaLeg(enriched, inputs.signal, inputs.display, registeredPlmn, leg5g, heard.isNotEmpty()))
            .sortedWith(compareBy<Cell>({ it.role.ordinal }, { -(it.signal.mainDbm ?: -200) }))

        remember(sub.simSlotIndex, cells)
        val carriers = CarrierResolver.resolve(cells, bandwidths, plmn, dictionary, modem, recentCells(sub.simSlotIndex))
            .map { withRecentSignal(sub.simSlotIndex, it) }
        val hasNrLeg = cells.any { it.rat == Rat.NR && it.role != CellRole.NEIGHBOUR }
        val announced = networkMode(cells, inputs.display, bandwidths, dataRat)
        // Android reports NR_NSA as soon as the anchor advertises EN-DC; only call it 5G with a live NR leg.
        val nrAvailable = !hasNrLeg && (announced == NetworkMode.NR_NSA || announced == NetworkMode.NR_NSA_MMWAVE)
        val mode = if (nrAvailable) (if (bandwidths.size > 1) NetworkMode.LTE_CA else NetworkMode.LTE) else announced

        val isDataSim = SubscriptionManager.getDefaultDataSubscriptionId() == sub.subscriptionId
        return SimState(
            subscriptionId = sub.subscriptionId,
            slotIndex = sub.simSlotIndex,
            simName = sub.carrierName?.toString(),
            simPlmn = simPlmn,
            registeredPlmn = registeredPlmn,
            operator = Operators.byPlmn(registeredPlmn ?: simPlmn),
            networkOperatorName = runCatching { tm.networkOperatorName }.getOrNull()?.takeIf { it.isNotBlank() },
            mode = mode,
            nrAvailable = nrAvailable,
            isRoaming = inputs.service?.roaming ?: false,
            isDataSim = isDataSim,
            cells = cells,
            carrierBandwidthsKhz = bandwidths,
            carriers = carriers,
            carriersFromModem = !modem.isNullOrEmpty(),
            updatedAtMillis = System.currentTimeMillis(),
            error = inputs.error,
            issues = NetworkStatus.issues(statusInput(tm, inputs.service, isDataSim)),
        )
    }

    /** What Android reports about this SIM's state, registrations and data settings. */
    @SuppressLint("MissingPermission")
    private fun statusInput(tm: TelephonyManager, service: ServiceState?, isDataSim: Boolean): NetworkStatus.Input {
        val sim = when (runCatching { tm.simState }.getOrDefault(TelephonyManager.SIM_STATE_UNKNOWN)) {
            TelephonyManager.SIM_STATE_READY -> NetworkStatus.Sim.READY
            TelephonyManager.SIM_STATE_ABSENT -> NetworkStatus.Sim.ABSENT
            TelephonyManager.SIM_STATE_PIN_REQUIRED -> NetworkStatus.Sim.PIN
            TelephonyManager.SIM_STATE_PUK_REQUIRED -> NetworkStatus.Sim.PUK
            TelephonyManager.SIM_STATE_NETWORK_LOCKED -> NetworkStatus.Sim.NETWORK_LOCKED
            TelephonyManager.SIM_STATE_PERM_DISABLED, TelephonyManager.SIM_STATE_CARD_IO_ERROR,
            TelephonyManager.SIM_STATE_CARD_RESTRICTED -> NetworkStatus.Sim.ERROR
            else -> NetworkStatus.Sim.UNKNOWN
        }
        val state = when (service?.state) {
            ServiceState.STATE_IN_SERVICE -> NetworkStatus.Service.IN_SERVICE
            ServiceState.STATE_OUT_OF_SERVICE -> NetworkStatus.Service.OUT_OF_SERVICE
            ServiceState.STATE_EMERGENCY_ONLY -> NetworkStatus.Service.EMERGENCY_ONLY
            ServiceState.STATE_POWER_OFF -> NetworkStatus.Service.POWER_OFF
            else -> NetworkStatus.Service.UNKNOWN
        }
        // Per-domain registration (rejects, emergency only) is known from Android 11.
        val registrations = if (android.os.Build.VERSION.SDK_INT >= 30 && service != null) registrationsOf(service) else emptyList()
        return NetworkStatus.Input(
            sim = sim,
            service = state,
            registrations = registrations,
            isDataSim = isDataSim,
            roaming = service?.roaming ?: false,
            dataEnabled = runCatching { tm.isDataEnabled }.getOrNull(),
            dataRoamingEnabled = if (android.os.Build.VERSION.SDK_INT >= 29) runCatching { tm.isDataRoamingEnabled }.getOrNull() else null,
        )
    }

    @androidx.annotation.RequiresApi(30)
    private fun registrationsOf(service: ServiceState): List<NetworkStatus.Registration> =
        service.networkRegistrationInfoList
            .filter { it.transportType == AccessNetworkConstants.TRANSPORT_TYPE_WWAN }
            .map {
                NetworkStatus.Registration(
                    cs = (it.domain and NetworkRegistrationInfo.DOMAIN_CS) != 0,
                    ps = (it.domain and NetworkRegistrationInfo.DOMAIN_PS) != 0,
                    registered = it.isRegistered,
                    searching = it.isSearching,
                    rejectCause = rejectCauseOf(it),
                    emergency = NetworkRegistrationInfo.SERVICE_TYPE_EMERGENCY in it.availableServices,
                )
            }

    /** Public from Android 15, present (hidden) before; missing on some builds. */
    @SuppressLint("NewApi")
    private fun rejectCauseOf(info: NetworkRegistrationInfo): Int = runCatching { info.rejectCause }.getOrDefault(0)

    /**
     * MIUI/MediaTek report SNR (and CQI) as 0 in CellInfo but give the real values in SignalStrength,
     * which is also what the status bar uses. Take the serving cell's quality figures from there.
     */
    private fun withRegistrySignal(cell: Cell, signal: SignalStrength?): Cell {
        signal ?: return cell
        if (android.os.Build.VERSION.SDK_INT < 29) return cell
        return when (cell.rat) {
            Rat.LTE -> {
                val lte = signal.getCellSignalStrengths(android.telephony.CellSignalStrengthLte::class.java).firstOrNull() ?: return cell
                val snr = lte.rssnr.takeIf { it != android.telephony.CellInfo.UNAVAILABLE && it in -30..50 }
                val cqi = lte.cqi.takeIf { it != android.telephony.CellInfo.UNAVAILABLE && it in 1..15 }
                val s = cell.signal
                cell.copy(
                    signal = s.copy(
                        snr = if (s.snr == null || s.snr == 0) snr ?: s.snr else s.snr,
                        cqi = s.cqi ?: cqi,
                        rsrq = s.rsrq ?: lte.rsrq.takeIf { it != android.telephony.CellInfo.UNAVAILABLE },
                    ),
                )
            }
            Rat.NR -> {
                val nr = signal.getCellSignalStrengths(CellSignalStrengthNr::class.java).firstOrNull() ?: return cell
                val sinr = nr.ssSinr.takeIf { it != android.telephony.CellInfo.UNAVAILABLE && it in -30..50 }
                val s = cell.signal
                cell.copy(signal = s.copy(ssSinr = if (s.ssSinr == null || s.ssSinr == 0) sinr ?: s.ssSinr else s.ssSinr))
            }
            else -> cell
        }
    }

    /** Last serving cell per SIM on the data technology, to stand in while CellInfo lists only the NR leg. */
    private val lastAnchor = java.util.concurrent.ConcurrentHashMap<Int, Pair<Cell, Long>>()

    /** Last measurement per SIM and physical cell (RAT, channel, PCI), with its time. */
    private val recent = java.util.concurrent.ConcurrentHashMap<String, Pair<CellSignal, Long>>()

    private val recentIds = java.util.concurrent.ConcurrentHashMap<String, CellIdentity>()

    private fun physKey(slot: Int, rat: Rat, channel: Int?, pci: Int?) =
        if (channel == null || pci == null) null else "$slot:$rat:$channel:$pci"

    private fun remember(slot: Int, cells: List<Cell>) {
        val now = System.currentTimeMillis()
        cells.forEach { c ->
            if (c.signal.mainDbm == null) return@forEach
            physKey(slot, c.rat, c.identity.channel, c.identity.physicalId)?.let {
                recent[it] = c.signal to now
                recentIds[it] = c.identity
            }
        }
    }

    private fun recentCells(slot: Int): List<CellIdentity> {
        val since = System.currentTimeMillis() - RECENT_MS
        return recent.entries.filter { it.key.startsWith("$slot:") && it.value.second >= since }.sortedByDescending { it.value.second }.mapNotNull { recentIds[it.key] }
    }

    /**
     * A secondary carrier the modem does not measure in this sample gets its last real measurement
     * (the modem lists the SCell among neighbours every few seconds), up to [RECENT_MS] old.
     */
    private fun withRecentSignal(slot: Int, carrier: Carrier): Carrier {
        if (carrier.isPrimary || carrier.cell?.signal?.mainDbm != null) return carrier
        val key = physKey(slot, carrier.rat, carrier.channel, carrier.physicalId) ?: return carrier
        val (signal, at) = recent[key] ?: return carrier
        val age = System.currentTimeMillis() - at
        if (age > RECENT_MS) return carrier
        val identity = carrier.identity ?: CellIdentity(
            rat = carrier.rat, plmn = null, cid = null, nodeId = null, localCellId = null, areaCode = null,
            physicalId = carrier.physicalId, channel = carrier.channel, band = carrier.band,
        )
        // Neighbour measurements carry MIUI's placeholder SNR of 0; show none rather than a fake value.
        val clean = signal.copy(snr = signal.snr?.takeIf { it != 0 }, cqi = null)
        val cell = Cell(identity.copy(bandwidthKhz = carrier.bandwidthKhz), clean, CellRole.SECONDARY, null, 0)
        return carrier.copy(cell = cell, identity = identity, signalAgeMs = age)
    }

    /**
     * In EN-DC (5G NSA) most modems do not list the NR leg in CellInfo, but they do report its
     * signal through [SignalStrength]. Add it as a secondary NR cell so the UI can show SS-RSRP.
     */
    private fun withNsaLeg(
        cells: List<Cell>,
        signal: SignalStrength?,
        display: Int?,
        plmn: Plmn?,
        reported: PhysicalChannel?,
        /** The modem's log shows 5G data coming in, whatever Android says. */
        receiving: Boolean = false,
    ): List<Cell> {
        if (cells.any { it.rat == Rat.NR && it.role != CellRole.NEIGHBOUR }) return cells
        // 5G (and its signal classes) exists from Android 10.
        if (android.os.Build.VERSION.SDK_INT < 29) return cells
        val nsa = display == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
            display == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED
        val nrSignal = signal?.getCellSignalStrengths(CellSignalStrengthNr::class.java)?.firstOrNull()
            ?.let(CellInfoParser::nrSignal)?.takeIf { it.ssRsrp != null || it.csiRsrp != null }
        if (nrSignal == null) {
            // MIUI/MediaTek list the EN-DC leg as an unregistered NR cell: that measured cell is the leg.
            if (!nsa && !receiving) return cells
            val leg = CarrierResolver.measuredLeg(cells, reported)
                ?: return if (receiving && reported != null) cells + legCell(plmn, reported, CellSignal()) else cells
            return cells.map { if (it === leg) it.copy(role = CellRole.SECONDARY) else it }
        }
        val parsed = nrSignal
        if (!nsa && cells.none { it.role == CellRole.PRIMARY && it.rat == Rat.LTE }) return cells
        val neighbour = CarrierResolver.measuredLeg(cells, reported)
        val leg = legCell(plmn, reported, parsed).let { if (neighbour == null) it else it.copy(identity = neighbour.identity) }
        return cells.filterNot { it === neighbour } + leg
    }

    /** The 5G leg as far as the carrier list describes it. */
    private fun legCell(plmn: Plmn?, reported: PhysicalChannel?, signal: CellSignal) = Cell(
        identity = CellIdentity(
            rat = Rat.NR, plmn = plmn, cid = null, nodeId = null, localCellId = null, areaCode = null,
            physicalId = reported?.pci, channel = reported?.channel, band = reported?.let(CarrierResolver::bandOf),
        ),
        signal = signal,
        role = CellRole.SECONDARY,
        taDistanceMeters = CellMath.nrTaMeters(signal.timingAdvanceMicros),
        timestampNanos = System.nanoTime(),
    )

    /**
     * On 5G SA some phones (Samsung) list the serving cell without its cell id, or not at all, while the
     * network registration has it: the gNB, TAC and channel are taken from there.
     */
    private fun withRegistration(cells: List<Cell>, inputs: Inputs): List<Cell> {
        if (android.os.Build.VERSION.SDK_INT < 30) return cells
        val registered = inputs.service?.networkRegistrationInfoList?.firstNotNullOfOrNull {
            if (it.transportType == AccessNetworkConstants.TRANSPORT_TYPE_WWAN && it.isRegistered) it.cellIdentity as? android.telephony.CellIdentityNr else null
        }?.let(CellInfoParser::nrIdentity) ?: return cells
        if (cells.any { it.role == CellRole.PRIMARY }) {
            return cells.map { if (it.role == CellRole.PRIMARY && it.rat == Rat.NR) it.copy(identity = NrNaming.complete(it.identity, registered)) else it }
        }
        val signal = inputs.signal?.getCellSignalStrengths(CellSignalStrengthNr::class.java)?.firstOrNull()?.let(CellInfoParser::nrSignal) ?: return cells
        return listOf(Cell(registered, signal, CellRole.PRIMARY, CellMath.nrTaMeters(signal.timingAdvanceMicros), System.nanoTime())) + cells
    }

    private fun networkMode(cells: List<Cell>, display: Int?, bandwidths: List<Int>, dataRat: Rat?): NetworkMode =
        ServingRat.mode(
            primaryRat = cells.firstOrNull { it.role == CellRole.PRIMARY }?.rat,
            dataRat = dataRat,
            overrideNsa = display == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA,
            overrideAdvanced = display == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED,
            overrideLteCa = display == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA,
            bandwidthCount = bandwidths.size,
        )

    /** The technology the phone is registered on for mobile data: NR means 5G SA; null when not registered. */
    private fun dataRat(service: ServiceState): Rat? {
        // The data registration is public from Android 11; before, the cells decide.
        if (android.os.Build.VERSION.SDK_INT < 30) return null
        val ps = service.networkRegistrationInfoList.firstOrNull {
            it.transportType == AccessNetworkConstants.TRANSPORT_TYPE_WWAN &&
                (it.domain and NetworkRegistrationInfo.DOMAIN_PS) != 0 && it.isRegistered
        } ?: return null
        return when (ps.accessNetworkTechnology) {
            TelephonyManager.NETWORK_TYPE_NR -> Rat.NR
            TelephonyManager.NETWORK_TYPE_LTE, NETWORK_TYPE_LTE_CA -> Rat.LTE
            TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA,
            TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSPAP -> Rat.WCDMA
            TelephonyManager.NETWORK_TYPE_GSM, TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_EDGE -> Rat.GSM
            else -> null
        }
    }

    companion object {
        private const val RECENT_MS = 60_000L
        private const val ANCHOR_HOLD_MS = 15_000L
        /** TelephonyManager.NETWORK_TYPE_LTE_CA, hidden in the SDK but reported by some modems. */
        private const val NETWORK_TYPE_LTE_CA = 19

        val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
    }
}
