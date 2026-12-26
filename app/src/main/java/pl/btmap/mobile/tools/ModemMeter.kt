package pl.btmap.mobile.tools

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pl.btmap.modem.LinkReading
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.Cell
import pl.btmap.modem.ModemCell
import pl.btmap.modem.mediatek.MtkLogFile
import pl.btmap.modem.mediatek.MtkRadio
import java.net.HttpURLConnection
import java.net.URL

/**
 * How the network uses each band of the data SIM (MIMO, modulation, damaged blocks) and which cells the
 * modem measures for both SIMs, on phones with a MediaTek modem and without root. While the Live screen is open it asks the phone's own DebugLoggerUI (the logger opened
 * from MediaTek's service menu) every ten seconds for a second and a half of modem recording, reads the values
 * out of it ([MtkRadio]) and deletes it. Shizuku's shell identity holds the permission that app asks of
 * its callers, and may read the folder it records to.
 *
 * There is no permanent recording: the modem writes up to 10 MB a second. The network uses MIMO only
 * while data flows, so a small download over mobile data runs meanwhile, unless the phone is receiving something anyway.
 */
object ModemMeter {

    enum class Failure {
        /** Another app is recording and nothing could be read from its file, which is left alone. */
        LOGGER_BUSY,
        /** The logger did not start or left no recording. */
        NO_RECORDING,
        /** The recording holds no data blocks that can be trusted. */
        NO_DATA,
    }

    private val _readings = MutableStateFlow<List<LinkReading>>(emptyList())
    /** Latest reading per band; [LinkReading.isFor] tells whether it still holds for a carrier. */
    val readings: StateFlow<List<LinkReading>> = _readings.asStateFlow()

    @Volatile private var cells: Pair<List<ModemCell>, Long> = emptyList<ModemCell>() to 0L

    /** What the modem measured for the SIM in [slot] within the last seconds. */
    fun cellsOf(slot: Int): List<Cell> {
        val (list, at) = cells
        if (SystemClock.elapsedRealtime() - at > CELLS_AGE_MS) return emptyList()
        return list.filter { it.slot == slot }.map { it.toCell(at * 1_000_000) }
    }

    /** The data SIM's slot and carriers at a moment. */
    class Connection(val slot: Int, val carriers: List<Carrier>)

    private val _measuring = MutableStateFlow(false)
    val measuring: StateFlow<Boolean> = _measuring.asStateFlow()

    private val _failure = MutableStateFlow<Failure?>(null)
    /** Why the last measurement gave nothing; null when it worked or none has finished. */
    val failure: StateFlow<Failure?> = _failure.asStateFlow()

    /** One at a time, also when the screen is left and opened again meanwhile. */
    private val lock = Mutex()

    /** Needs the package named in the manifest's `<queries>` (Android 11+). */
    fun isSupported(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(LOGGER, 0) }.isSuccess

    /** A reading from another source (Qualcomm's modem log). */
    fun publish(readings: List<LinkReading>) {
        if (readings.isNotEmpty()) _readings.update { LinkReading.merge(it, readings, System.currentTimeMillis()) }
    }

    /** Measures every [PERIOD_MS] until cancelled. [current] is null while there is no connection. */
    suspend fun keepMeasuring(context: Context, shizuku: ShizukuBridge, current: () -> Connection?) {
        var inVain = 0
        while (currentCoroutineContext().isActive) {
            if (current() == null) { delay(1_000); continue }
            val started = SystemClock.elapsedRealtime()
            val failure = lock.withLock { measureOnce(context.applicationContext, shizuku, current) }
            _failure.value = failure
            inVain = if (failure == null) 0 else inVain + 1
            // Without mobile data, or with a logger that does not answer, it is tried only now and then.
            val period = if (inVain >= 3) SLOW_PERIOD_MS else PERIOD_MS
            delay((started + period - SystemClock.elapsedRealtime()).coerceAtLeast(1_000))
        }
    }

    private suspend fun measureOnce(context: Context, shizuku: ShizukuBridge, current: () -> Connection?): Failure? {
        _measuring.value = true
        return try {
            withContext(Dispatchers.IO) { record(context, shizuku, current) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "measurement failed", e)
            Failure.NO_RECORDING
        } finally {
            _measuring.value = false
        }
    }

    private suspend fun record(context: Context, shizuku: ShizukuBridge, current: () -> Connection?): Failure? = coroutineScope {
        val started = SystemClock.elapsedRealtime()
        val process = shizuku.stream("sh", "-c", RECORD) ?: return@coroutineScope Failure.NO_RECORDING
        val files = ArrayList<String>()
        var folder: String? = null
        var busy = false
        var part: String? = null
        var before: Connection? = null
        try {
            process.inputStream.bufferedReader().forEachLine { line ->
                when {
                    line == "BUSY" || line.startsWith("REC ") -> {
                        if (line == "BUSY") busy = true else folder = line.removePrefix("REC ")
                        before = current()
                        launch {
                            // Without the download there is only less to measure.
                            try { makeTraffic(context) } catch (e: SecurityException) { Log.w(TAG, "no test download", e) }
                        }
                    }
                    line.startsWith("FILE ") -> files += line.removePrefix("FILE ")
                    line.startsWith("PART ") -> part = line.removePrefix("PART ")
                }
            }
            if (busy && part == null) return@coroutineScope Failure.LOGGER_BUSY
            if (!busy && files.isEmpty()) return@coroutineScope Failure.NO_RECORDING
            val start = before ?: return@coroutineScope Failure.NO_DATA
            val end = current()?.takeIf { it.slot == start.slot } ?: return@coroutineScope Failure.NO_DATA
            val radio = MtkRadio()
            part?.let { command ->
                val dd = shizuku.stream("sh", "-c", command) ?: return@coroutineScope Failure.LOGGER_BUSY
                try {
                    MtkLogFile.readPart(dd.inputStream, radio::feed)
                } finally {
                    dd.destroy()
                }
            }
            for (file in files) {
                val cat = shizuku.stream("cat", file) ?: continue
                try {
                    MtkLogFile.read(cat.inputStream, radio::feed)
                } finally {
                    cat.destroy()
                }
            }
            val measured = radio.carriers(start.slot)
            val found = radio.cells()
            if (found.isNotEmpty()) cells = found to SystemClock.elapsedRealtime()
            Log.i(TAG, "${SystemClock.elapsedRealtime() - started} ms, records ${radio.records}, rejected ${radio.rejected}, cells ${found.size}, carriers $measured")
            val now = System.currentTimeMillis()
            publish(measured.mapNotNull { LinkReading.of(it, start.carriers, end.carriers, now) })
            if (measured.isEmpty()) Failure.NO_DATA else null
        } finally {
            process.destroy()
            folder?.let { shizuku.exec("sh", "-c", "$SEND clear_logs_$it >/dev/null 2>&1") }
        }
    }

    /**
     * Up to [DOWNLOAD_BYTES] over mobile data, thrown away. Not when the phone receives enough anyway,
     * and never in roaming.
     */
    private suspend fun makeTraffic(context: Context) {
        val at = TrafficStats.getMobileRxBytes()
        delay(250)
        if (TrafficStats.getMobileRxBytes() - at > ENOUGH_BYTES) return
        withMobileNetwork(context) { network ->
            val cm = context.getSystemService(ConnectivityManager::class.java)
            if (cm?.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING) != true) return@withMobileNetwork
            val until = SystemClock.elapsedRealtime() + RECORD_MS
            runCatching {
                val conn = network.openConnection(URL("https://speed.cloudflare.com/__down?bytes=$DOWNLOAD_BYTES")) as HttpURLConnection
                conn.connectTimeout = 2_000
                conn.readTimeout = 2_000
                var whole = false
                try {
                    val buffer = ByteArray(1 shl 16)
                    conn.inputStream.use { input ->
                        while (isActive && !whole && SystemClock.elapsedRealtime() < until) whole = input.read(buffer) < 0
                    }
                } finally {
                    // Read to its end, the connection stays open for the next measurement.
                    if (!whole) conn.disconnect()
                }
            }.onFailure { Log.i(TAG, "test download: ${it.message}") }
        }
    }

    /** Runs [block] on the mobile network, also while the phone is on Wi-Fi; not at all when mobile data is off. */
    private suspend fun withMobileNetwork(context: Context, block: suspend CoroutineScope.(Network) -> Unit) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val active = cm.activeNetwork
        if (cm.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) {
            // Open connections belong to this object, not to the network it stands for.
            val network = mobile?.takeIf { it == active } ?: active!!.also { mobile = it }
            coroutineScope { block(network) }
            return
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val available = CompletableDeferred<Network>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { available.complete(network) }
        }
        cm.requestNetwork(request, callback)
        try {
            val network = withTimeoutOrNull(3_000) { available.await() } ?: return
            coroutineScope { block(network) }
        } finally {
            cm.unregisterNetworkCallback(callback)
        }
    }

    private var mobile: Network? = null

    private const val TAG = "ModemMeter"
    private const val LOGGER = "com.debug.loggerui"
    private const val RECORD_MS = 1_500
    /** Longer than [PERIOD_MS], so the cells stay on the list from one measurement to the next. */
    private const val CELLS_AGE_MS = 16_000L
    private const val DOWNLOAD_BYTES = 300_000
    /** The last ~3 seconds of a recording made by another app, which grows by about 3 MB a second. */
    private const val PART_BYTES = 10_000_000
    /** Received in a quarter of a second: enough data blocks come without a download. */
    private const val ENOUGH_BYTES = 100_000
    private const val PERIOD_MS = 10_000L
    private const val SLOW_PERIOD_MS = 60_000L

    /** The logger's own interface for commands from a computer; target 2 is the modem log. */
    private const val SEND = "am broadcast -a $LOGGER.ADB_CMD -n $LOGGER/.framework.LogReceiver --ei cmd_target 2 -e cmd_name"

    /**
     * Records for [RECORD_MS] and prints `REC folder` once it runs, then `FILE path` for each
     * finished file. Should the app die meanwhile, the detached part finds the recording still there,
     * stops the recorder and deletes it.
     *
     * When another app already has the logger running, it prints `BUSY` and a while later
     * `PART command`, which reads the end of that recording; nothing is started, stopped or deleted
     * then. The logger sets no property while it runs, but the file it writes is called `.tmp`. Growth
     * alone is a poor sign: on a POCO X6 Pro it pauses for almost a second.
     */
    private val RECORD = """
        D=/data/debuglogger/mdlog1
        list() { ls "${'$'}D" 2>/dev/null | grep '^MDLog1_'; }
        size() { du -k "${'$'}1" 2>/dev/null | tail -n 1 | cut -f1; }
        old="${'$'}(list)"
        fresh() { list | while read x; do echo "${'$'}old" | grep -qxF "${'$'}x" || echo "${'$'}x"; done | head -n 1; }
        busy() {
          [ -n "${'$'}(find "${'$'}D" -name '*.tmp' -mmin -1 2>/dev/null | head -n 1)" ] && return 0
          s="${'$'}(size "${'$'}D")"; k=0
          while [ ${'$'}k -lt 5 ]; do
            sleep 0.5; k=${'$'}((k+1))
            [ "${'$'}s" != "${'$'}(size "${'$'}D")" ] && return 0
          done
          return 1
        }
        if [ -n "${'$'}old" ] && busy; then
          echo BUSY
          sleep ${RECORD_MS / 1000.0 + 0.7}
          f="${'$'}(ls -t "${'$'}D"/MDLog1_*/*.muxz* 2>/dev/null | head -n 1)"
          n="${'$'}(stat -c %s "${'$'}f" 2>/dev/null)"
          [ -n "${'$'}n" ] && echo "PART dd if='${'$'}f' bs=65536 skip=${'$'}((n > $PART_BYTES ? (n - $PART_BYTES) / 65536 : 0)) count=${PART_BYTES / 65536 + 1} 2>/dev/null"
          exit
        fi
        $SEND start >/dev/null 2>&1
        new=; i=0
        while [ -z "${'$'}new" ] && [ ${'$'}i -lt 32 ]; do
          sleep 0.25; i=${'$'}((i+1))
          new="${'$'}(fresh)"
        done
        if [ -z "${'$'}new" ]; then
          # It may start late, or have been running for another app all along.
          busy; b=${'$'}?
          new="${'$'}(fresh)"
          if [ -z "${'$'}new" ]; then
            [ ${'$'}b -eq 0 ] || $SEND stop >/dev/null 2>&1
            exit
          fi
        fi
        export D new
        setsid sh -c 'sleep 20; [ -d "${'$'}D/${'$'}new" ] && $SEND stop; sleep 30; [ -d "${'$'}D/${'$'}new" ] && $SEND clear_logs_${'$'}D/${'$'}new' >/dev/null 2>&1 </dev/null &
        echo "REC ${'$'}D/${'$'}new"
        sleep ${RECORD_MS / 1000.0}
        $SEND stop >/dev/null 2>&1
        a=; b=0; i=0
        while [ "${'$'}a" != "${'$'}b" ] && [ ${'$'}i -lt 20 ]; do
          a="${'$'}b"; sleep 0.7; i=${'$'}((i+1)); b="${'$'}(size "${'$'}D/${'$'}new")"
        done
        for f in "${'$'}D/${'$'}new"/*.muxz; do [ -f "${'$'}f" ] && echo "FILE ${'$'}f"; done
    """.trimIndent()
}
