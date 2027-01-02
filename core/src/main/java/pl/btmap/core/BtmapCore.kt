package pl.btmap.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import android.location.LocationManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pl.btmap.core.api.BtmapApi
import pl.btmap.core.api.NodeKey
import pl.btmap.core.api.Station
import pl.btmap.core.location.Geo
import pl.btmap.core.location.GeoFix
import pl.btmap.core.location.LocationTracker
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.CarrierSource
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.SimState
import pl.btmap.core.radio.Bands
import pl.btmap.core.model.NetworkSnapshot
import pl.btmap.core.coverage.CoverageRecorder
import pl.btmap.core.track.RouteUploader
import pl.btmap.core.track.TrackRecorder
import pl.btmap.core.stations.StationRepository
import pl.btmap.core.telephony.CellDictionary
import kotlinx.coroutines.withContext
import pl.btmap.core.telephony.CellMonitor
import pl.btmap.core.telephony.PhysicalChannel
import pl.btmap.core.telephony.PhysicalChannelReader
import java.io.File

/** Everything a screen needs, in one immutable value. */
data class LiveState(
    val snapshot: NetworkSnapshot = NetworkSnapshot.EMPTY,
    val fix: GeoFix? = null,
    /** BTMap station per node; a key mapped to null means "looked up, not on BTMap". */
    val stations: Map<NodeKey, Station?> = emptyMap(),
    val running: Boolean = false,
    val apiError: String? = null,
    /** Neighbours named from the station database, by [NeighbourKey]; null = looked up, not found. */
    val neighbours: Map<NeighbourKey, StationRepository.NeighbourMatch?> = emptyMap(),
    /** The station database's rows for each looked-up cell; an empty list = the cell is not listed. */
    val dbCells: Map<pl.btmap.core.stations.DbCellKey, List<pl.btmap.core.stations.StationDb.CellRecord>> = emptyMap(),
    /** Nodes whose last online lookup failed (no connection, timeout); retried every 30 s. */
    val failedNodes: Set<NodeKey> = emptySet(),
    /** GPS is probably jammed: it says a place the phone cannot be at. [fix] never comes from it then. */
    val gpsTrouble: pl.btmap.core.location.GpsTrouble? = null,
) {
    /**
     * The database row that describes this cell (TAC, PCI, channel), or null if unknown. A cell id
     * listed several times (GSM, without a node) counts only when one row has the phone's LAC or
     * there is a single row; otherwise it cannot be told which one is meant.
     */
    fun dbCellOf(identity: CellIdentity): pl.btmap.core.stations.StationDb.CellRecord? {
        val rows = pl.btmap.core.stations.DbCellKey.of(identity)?.let { dbCells[it] }.orEmpty()
        return rows.firstOrNull { it.area != null && it.area == identity.areaCode }
            ?: rows.singleOrNull()
            ?: rows.firstOrNull()?.takeIf { identity.rat == Rat.LTE || identity.rat == Rat.NR }
    }

    /** True when the cell was looked up and the database does not list it (a new cell). */
    fun isNewInDb(identity: CellIdentity): Boolean =
        pl.btmap.core.stations.DbCellKey.of(identity)?.let { dbCells[it]?.isEmpty() } == true

    /**
     * Database match for a cell without a cell id, seen by a SIM on [plmn]: a neighbour, or the 5G
     * leg of NSA. [anchor] is the LTE cell the 5G leg is attached to.
     */
    fun neighbourOf(cell: Cell, plmn: Plmn?, anchor: Cell? = null): StationRepository.NeighbourMatch? =
        NeighbourKey.of(cell.identity, plmn, fix, anchor)?.let { neighbours[it] }

    /** Station of a logged cell, judged from where it was caught and not from where the phone is now. */
    fun stationOf(entry: LogEntry): Station? = stationOf(entry.identity, entry.simPlmn, entry.place)

    /** Station of a cell heard at [place], also when it had no cell id. */
    fun stationOf(identity: CellIdentity, simPlmn: Plmn?, place: GeoFix?): Station? =
        stationOf(identity, place) ?: matchOf(identity, simPlmn, place)?.takeIf { it.likely }?.station

    /** The match behind [stationOf] when the cell had no cell id; null when its number names the station. */
    fun matchOf(entry: LogEntry): StationRepository.NeighbourMatch? = matchOf(entry.identity, entry.simPlmn, entry.place)

    fun matchOf(identity: CellIdentity, simPlmn: Plmn?, place: GeoFix?): StationRepository.NeighbourMatch? =
        NeighbourKey.of(identity, simPlmn, place)?.let { neighbours[it] }

    /**
     * BTMap station of a cell. A search hit that is not a community node link and lies further than
     * [MAX_UNLINKED_DISTANCE_M] from the phone is a coincidental stationId match, so it is dropped.
     */
    fun stationOf(cell: Cell): Station? = stationOf(cell.identity)

    fun stationOf(identity: CellIdentity, at: GeoFix? = fix): Station? {
        val station = NodeKey.of(identity)?.let { stations[it] } ?: return null
        // gNB numbers are not a fixed part of a 5G cell id, so a number can also fit a station of
        // another city (Warsaw's SA cell shown in Łódź): 5G is checked by distance even when listed.
        if ((station.nodeLinked && identity.rat != Rat.NR) || at == null) return station
        val distance = Geo.distanceMeters(at.lat, at.lng, station.lat, station.lng)
        return station.takeIf { distance <= MAX_UNLINKED_DISTANCE_M }
    }

    /** Carriers of a SIM: from the modem when readable, otherwise as inferred by the monitor. Never from a database. */
    fun carriersOf(sim: SimState): List<Carrier> = sim.carriers

    companion object {
        const val MAX_UNLINKED_DISTANCE_M = 35_000
    }
    fun isLookedUp(cell: Cell): Boolean = NodeKey.of(cell)?.let { it in stations } ?: true

    /** The online lookup of this cell's station failed last time (it is retried). */
    fun lookupFailed(cell: Cell): Boolean = NodeKey.of(cell)?.let { it in failedNodes } == true
}

/**
 * Entry point of the core: owns the modem monitor, location tracker, BTMap lookups and session log.
 * Call [start] once permissions are granted and [stop] when the UI / service no longer needs data.
 */
class BtmapCore(
    context: Context,
    apiBaseUrl: String,
    refreshIntervalMs: Long = PowerMode.LIVE.cellRefreshMs,
    /** Cells of a SIM slot read from the modem's log a moment ago (see the `modem` module). */
    modemCells: (Int) -> List<Cell> = { emptyList() },
    /** 5G carriers a SIM slot receives data on, from the modem's log. */
    servingNr: (Int) -> List<pl.btmap.core.telephony.NrServing> = { emptyList() },
) {
    val dictionary = CellDictionary(File(context.filesDir, "cell-dictionary.json"))
    /** Carrier configuration straight from the modem (needs the DUMP permission granted over adb). */
    val physicalChannels = PhysicalChannelReader(context)
    @Volatile private var latestChannels: Map<Int, List<PhysicalChannel>>? = null
    val monitor = CellMonitor(context, refreshIntervalMs, dictionary, modemCells, servingNr) { latestChannels }
    val location = LocationTracker(context)
    val api = BtmapApi(apiBaseUrl)

    /** Downloaded station database (BTMap without UKE, or BTSearch) used for station lookups. */
    val stations = StationRepository(context)
    val log = CellLog(File(context.filesDir, "cell-log.json"))

    /** Timeline of serving-cell changes (handover, PCI, band, loss of service). */
    val events = CellEventLog(File(context.filesDir, "cell-events.json"))

    /** Crowdsourced coverage measurements, queued for upload. */
    val coverage = CoverageRecorder(File(context.filesDir, "coverage-queue.json"))

    /** Routes travelled with the signal along them. */
    val track = TrackRecorder(File(context.filesDir, "track.json"))
    /** Sends finished routes to the user's account, only when they turned it on. */
    val routes = RouteUploader(File(context.filesDir, "routes-sent.json"), track, coverage.privacy)

    private val _coverageUploads = MutableStateFlow(0)
    /** Bumped after every successful coverage upload, so the map reloads its tiles. */
    val coverageUploads: StateFlow<Int> = _coverageUploads.asStateFlow()

    fun coverageUploaded(sent: Int) {
        if (sent > 0) _coverageUploads.update { it + 1 }
    }

    /** Coverage is recorded only with the user's consent. */
    @Volatile var coverageEnabled: Boolean = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private val inFlight = mutableSetOf<NodeKey>()
    /** Cells whose database record is being read; declared before init, which clears it. */
    private val cellsInFlight = mutableSetOf<pl.btmap.core.stations.DbCellKey>()
    /** Last failed lookup per node, so an offline phone does not retry on every refresh. */
    private val failedAt = mutableMapOf<NodeKey, Long>()

    init {
        scope.launch(Dispatchers.IO) { log.loadFromDisk(); events.loadFromDisk() }
        scope.launch(Dispatchers.IO) { stations.dropStoredBtmap() }
        // New data or another database: forget resolved stations so cells are looked up again.
        scope.launch {
            stations.version.collect {
                synchronized(inFlight) { failedAt.clear() }
                synchronized(cellsInFlight) { cellsInFlight.clear() }
                _state.update { it.copy(stations = emptyMap(), neighbours = emptyMap(), dbCells = emptyMap()) }
            }
        }
    }

    fun hasPermissions() = monitor.hasPermissions()

    /** Empties the cell log, on disk too. */
    fun clearLog() {
        log.clear()
        events.clear()
        scope.launch(Dispatchers.IO) {
            runCatching { log.flush() }
            runCatching { events.flush() }
        }
    }

    /** Looks up the BTMap station of a cell that is not being served right now (e.g. from the log). */
    fun ensureStation(entry: LogEntry) = ensureStation(entry.identity, entry.simPlmn, entry.place)

    fun ensureStation(identity: CellIdentity, simPlmn: Plmn?, place: GeoFix?) {
        NodeKey.of(identity)?.let { lookup(listOf(it), place) }
        lookupCells(listOf(identity))
        val at = place ?: return
        NeighbourKey.of(identity, simPlmn, at)?.let { nameByPlace(listOf(it), at) }
    }

    private val _mode = MutableStateFlow(PowerMode.LIVE)
    val mode: StateFlow<PowerMode> = _mode.asStateFlow()

    /** Last time a snapshot was logged, and which serving cells it had. */
    private var lastSampleAt = 0L
    private var lastServingKeys: Set<String> = emptySet()

    /**
     * Switches the power profile. Cheap to call often; only what changed is restarted.
     * GPS is re-requested with the new pace, the cell poll interval changes in place.
     */
    fun setMode(mode: PowerMode) {
        if (_mode.value == mode) return
        _mode.value = mode
        monitor.setRefreshInterval(refreshFor(mode))
    }

    /** Cell refresh while the app is on screen, or in the background without limits; user setting (1–5 s). */
    @Volatile private var liveRefreshMs = PowerMode.LIVE.cellRefreshMs

    fun setLiveRefreshMs(ms: Long) {
        liveRefreshMs = ms.coerceIn(1_000, 10_000)
        if (_mode.value.atScreenPace) monitor.setRefreshInterval(liveRefreshMs)
    }

    private fun refreshFor(mode: PowerMode) = if (mode.atScreenPace) liveRefreshMs else mode.cellRefreshMs

    /** Switches the BTMap server; stations are looked up again from the new one. */
    fun setApiBaseUrl(url: String) {
        scope.launch {
            api.setBaseUrl(url)
            synchronized(inFlight) { failedAt.clear() }
            _state.update { it.copy(stations = emptyMap(), apiError = null) }
        }
    }

    /** Forgets learned cells (used to identify neighbours and CA secondaries). */
    fun clearDictionary() {
        dictionary.clear()
        scope.launch(Dispatchers.IO) { runCatching { dictionary.flush() } }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized
    fun start() {
        if (jobs.isNotEmpty()) return
        _state.update { it.copy(running = true) }
        monitor.setRefreshInterval(refreshFor(_mode.value))
        jobs = listOf(
            scope.launch {
                monitor.snapshots().collect { snap ->
                    position.onNetworks(snap)
                    // The first position may be older than the first look at the network.
                    _state.update { s -> s.copy(snapshot = snap, fix = s.fix?.takeIf(position::recheck), gpsTrouble = position.trouble) }
                    // Every snapshot, not just the throttled samples: no change may slip through.
                    events.record(snap, _state.value.fix)
                    if (shouldSample(snap)) {
                        // A cell seen for the first time is saved at once, so a short visit survives the app being stopped.
                        if (log.record(snap, _state.value.fix)) scope.launch(Dispatchers.IO) { runCatching { log.flush() } }
                        resolveStations(snap)
                        resolveNeighbours(snap)
                        if (coverageEnabled) coverage.record(_state.value)
                        recordTrack()
                        _samples.tryEmit(_state.value)
                    }
                }
            },
            scope.launch {
                combine(_mode, routeGps) { m, gps -> m to gps }.flatMapLatest { (m, gps) ->
                    // Screen off: GPS at a route pace when routes are recorded, else no GPS of our own.
                    val route = gps && m == PowerMode.IDLE
                    location.fixes(
                        if (route) ROUTE_PROVIDERS else m.locationProviders,
                        if (route) ROUTE_INTERVAL_MS else m.locationIntervalMs,
                        if (route) ROUTE_MIN_DISTANCE_M else m.locationMinDistanceM,
                        position,
                    ).catch { /* No location permission or providers off: keep cells running. */ }
                }.collect { fix ->
                    _state.update { it.copy(fix = fix, gpsTrouble = position.trouble) }
                    coverage.follow(fix)
                    dictionary.here = fix.lat to fix.lng
                    // The route follows the position, not only cell reports: with the screen off
                    // the modem may stay quiet for minutes while the phone moves.
                    recordTrack()
                }
            },
            scope.launch(Dispatchers.IO) {
                // Same pace as the cell refresh; checks the permission each time so a grant over
                // adb takes effect without restarting the app.
                while (true) {
                    latestChannels = if (physicalChannels.isAvailable) physicalChannels.read() else null
                    delay(refreshFor(_mode.value))
                }
            },
            scope.launch(Dispatchers.IO) {
                while (true) {
                    delay(_mode.value.flushMs)
                    runCatching { dictionary.flush() }
                    runCatching { log.flush() }
                    runCatching { events.flush() }
                    runCatching { coverage.flush() }
                    runCatching { track.flush() }
                }
            },
        )
    }

    /** Adds a route point if due; a new serving cell is saved to disk at once, with the point where it happened. */
    private fun recordTrack() {
        if (track.record(_state.value)) {
            scope.launch(Dispatchers.IO) {
                runCatching { track.flush() }
                runCatching { log.flush() }
                runCatching { events.flush() }
            }
        }
    }

    private val position = pl.btmap.core.location.PositionCheck()

    private val routeGps = MutableStateFlow(true)

    /** Whether the route is recorded with GPS while the screen is off (costs some battery). */
    fun setRouteGps(on: Boolean) {
        routeGps.value = on
    }

    private val _samples = MutableSharedFlow<LiveState>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * Throttled state for consumers that should not wake on every signal callback (the
     * notification): at most one per [PowerMode.sampleMs], but immediately on a handover.
     */
    val samples: SharedFlow<LiveState> = _samples.asSharedFlow()

    private fun shouldSample(snap: NetworkSnapshot): Boolean {
        val keys = snap.sims.flatMap { sim -> sim.carriers.map { "${sim.slotIndex}:${it.rat}:${it.channel}:${it.physicalId}" } }.toSet()
        val now = System.currentTimeMillis()
        val due = now - lastSampleAt >= _mode.value.sampleMs || keys != lastServingKeys
        if (due) {
            lastSampleAt = now
            lastServingKeys = keys
        }
        return due
    }

    @Synchronized
    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        scope.launch(Dispatchers.IO) {
            runCatching { dictionary.flush() }
            runCatching { log.flush() }
            runCatching { events.flush() }
            runCatching { track.flush() }
        }
        _state.update { it.copy(running = false) }
    }

    /** Looks up BTMap stations for serving cells that were not resolved yet. */
    private fun resolveStations(snap: NetworkSnapshot) {
        // Serving cells, and neighbours whose eNB is already known (learned earlier on this phone).
        lookup(snap.sims.flatMap { sim -> sim.cells }.mapNotNull(NodeKey::of), _state.value.fix)
        lookupCells(snap.sims.flatMap { sim -> sim.cells.filter { it.isServing }.map { it.identity } })
    }

    /** Reads the database's record of each cell (TAC, PCI, channel), to show what the network changed. */
    private fun lookupCells(ids: List<CellIdentity>) {
        val keys = ids.mapNotNull(pl.btmap.core.stations.DbCellKey::of).distinct().filter { it !in _state.value.dbCells }
        for (key in keys) {
            if (!synchronized(cellsInFlight) { cellsInFlight.add(key) }) continue
            scope.launch(Dispatchers.IO) {
                val rows = stations.cellRecords(key)
                _state.update { it.copy(dbCells = it.dbCells + (key to rows)) }
            }
        }
    }

    /**
     * Names cells measured without a cell id (channel + PCI only) with the likeliest station around
     * (see NeighbourArea): neighbours, and the 5G leg of NSA.
     */
    private fun resolveNeighbours(snap: NetworkSnapshot) {
        val state = _state.value
        val fix = state.fix ?: return
        val keys = snap.sims.flatMap { sim ->
            val plmn = sim.registeredPlmn ?: sim.simPlmn
            sim.cells.mapNotNull { NeighbourKey.of(it.identity, plmn, fix, sim.primary.takeIf { _ -> it.role == CellRole.SECONDARY }) }
        }.distinct()
        nameByPlace(keys, fix)
    }

    private fun nameByPlace(keys: List<NeighbourKey>, fix: GeoFix) {
        val state = _state.value
        if (keys.all { it in state.neighbours }) return
        scope.launch(Dispatchers.IO) {
            val cells = keys.associateWith { StationRepository.Measured(it.plmn, it.rat, it.channel, it.pci, it.anchor, dictionary.servedBy(it.plmn, it.rat, it.channel, it.pci)) }
            val matches = stations.findNeighbours(cells.values.toList(), fix.lat, fix.lng)
            val found = keys.associateWith { k -> matches[cells.getValue(k)] ?: learnedMatch(k) }
            _state.update { it.copy(neighbours = (it.neighbours + found).let { m -> if (m.size > 6_000) found else m }) }
        }
    }

    /** A neighbour no database lists, by the cell the phone once learned with the same channel and PCI. */
    private fun learnedMatch(k: NeighbourKey): StationRepository.NeighbourMatch? {
        // 5G PCIs repeat from city to city on the same channel (123 is both in Warsaw and in Łódź).
        if (k.rat == Rat.NR) return null
        val id = dictionary.lookupAnywhere(k.plmn, k.rat, k.channel, k.pci) ?: return null
        return StationRepository.NeighbourMatch(NodeKey.of(id)?.let(stations::find), id.nodeId, id.localCellId?.toLong(), id.areaCode, confidence = 0.0)
    }

    /** [fix]: where the cells were heard. */
    private fun lookup(candidates: List<NodeKey>, fix: GeoFix?) {
        val keys = candidates.distinct().filter { it !in _state.value.stations }
        val now = System.currentTimeMillis()
        for (key in keys) {
            val claimed = synchronized(inFlight) {
                now - (failedAt[key] ?: 0L) >= RETRY_AFTER_MS && inFlight.add(key)
            }
            if (!claimed) continue
            scope.launch {
                try {
                    // The user's own file and BTSearch (when downloaded) first, then btmap.pl online.
                    val near = { s: Station -> fix == null || Geo.distanceMeters(fix.lat, fix.lng, s.lat, s.lng) <= LiveState.MAX_UNLINKED_DISTANCE_M }
                    // A Play 5G cell without a listed gNB is on the station of its eNB.
                    val station = listOfNotNull(key, key.lteTwin).firstNotNullOfOrNull { k ->
                        withContext(Dispatchers.IO) { stations.find(k) }?.takeIf { key.rat != Rat.NR || near(it) }
                    } ?: listOfNotNull(key, key.lteTwin).firstNotNullOfOrNull { k -> api.stationFor(k)?.takeIf { key.rat != Rat.NR || near(it) } }
                    synchronized(inFlight) { failedAt.remove(key) }
                    _state.update { it.copy(stations = it.stations + (key to station), apiError = null, failedNodes = it.failedNodes - key) }
                } catch (e: Exception) {
                    // Leave the key unresolved; it is retried after RETRY_AFTER_MS.
                    synchronized(inFlight) { failedAt[key] = System.currentTimeMillis() }
                    _state.update { it.copy(apiError = e.message ?: e.javaClass.simpleName, failedNodes = it.failedNodes + key) }
                } finally {
                    synchronized(inFlight) { inFlight.remove(key) }
                }
            }
        }
    }

    private companion object {
        const val RETRY_AFTER_MS = 30_000L

        /** Route with the screen off: GPS every 5 s once the phone has moved 20 m; network as a fallback. */
        val ROUTE_PROVIDERS = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        const val ROUTE_INTERVAL_MS = 5_000L
        const val ROUTE_MIN_DISTANCE_M = 20f
    }
}

/**
 * A neighbour as the modem reports it: network of the SIM, technology, channel and PCI, plus the
 * area (~500 m grid) it was seen in: the same PCI on the same channel exists all over Poland, and in
 * a city other stations are heard a few streets away.
 */
data class NeighbourKey(
    val plmn: Plmn, val rat: Rat, val channel: Int, val pci: Int, val area: Long,
    /** eNB of the LTE cell a 5G leg is attached to: the leg is usually on the same mast. */
    val anchor: Long? = null,
) {
    companion object {
        fun of(id: CellIdentity, simPlmn: Plmn?, fix: GeoFix?, anchor: Cell? = null): NeighbourKey? {
            if (id.cid != null || fix == null) return null
            val plmn = id.plmn ?: simPlmn ?: return null
            val area = Math.round(fix.lat * 200) * 1_000_000 + Math.round(fix.lng * 130)
            return NeighbourKey(plmn, id.rat, id.channel ?: return null, id.physicalId ?: return null, area, anchor?.identity?.takeIf { it.rat == Rat.LTE && id.rat == Rat.NR }?.nodeId)
        }
    }
}
