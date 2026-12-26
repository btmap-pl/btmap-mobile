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
import pl.btmap.core.diag.MimoReading
import pl.btmap.core.diag.MtkMimo
import pl.btmap.core.diag.MtkModemLog
import pl.btmap.core.model.Carrier
import java.net.HttpURLConnection
import java.net.URL

/**
 * MIMO layers and modulation of each band the data SIM uses, on phones with a MediaTek modem and
 * without root. While the Live screen is open it asks the phone's own DebugLoggerUI (the logger opened
 * from MediaTek's service menu) every now and then for two seconds of modem recording, reads the values
 * out of it ([MtkMimo]) and deletes it. Shizuku's shell identity holds the permission that app asks of
 * its callers, and may read the folder it records to.
 *
 * There is no permanent recording: the modem writes about 10 MB a second. A new measurement comes when
 * the bands or cells change, otherwise once a minute. The network uses MIMO only while data flows, so
 * a small download over mobile data runs meanwhile, unless the phone is receiving something anyway.
 */
object MimoMeter {

    enum class Failure {
        /** Someone is already recording; it is left alone. */
        LOGGER_BUSY,
        /** The logger did not start or left no recording. */
        NO_RECORDING,
        /** The recording holds no data blocks that can be trusted. */
        NO_DATA,
    }

    private val _readings = MutableStateFlow<List<MimoReading>>(emptyList())
    /** Latest reading per band; [MimoReading.isFor] tells whether it still holds for a carrier. */
    val readings: StateFlow<List<MimoReading>> = _readings.asStateFlow()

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
    fun publish(readings: List<MimoReading>) {
        if (readings.isNotEmpty()) _readings.update { MimoReading.merge(it, readings, System.currentTimeMillis()) }
    }

    /** Measures again and again until cancelled. [carriers] gives the data SIM's carriers of the moment. */
    suspend fun keepMeasuring(context: Context, shizuku: ShizukuBridge, carriers: () -> List<Carrier>) {
        var measured: Set<Any>? = null
        var next = 0L
        var missing = 0
        while (currentCoroutineContext().isActive) {
            val now = SystemClock.elapsedRealtime()
            val cells = carriers().mapTo(HashSet<Any>()) { Triple(it.rat, it.band?.number, it.physicalId) }
            val changed = cells != measured && missing == 0
            if (cells.isNotEmpty() && now >= (if (changed) next - PERIOD_MS + AFTER_CHANGE_MS else next)) {
                val failure = lock.withLock { measureOnce(context.applicationContext, shizuku, carriers) }
                _failure.value = failure
                // A logger that does not answer is not asked every minute.
                missing = if (failure == Failure.NO_RECORDING || failure == Failure.LOGGER_BUSY) missing + 1 else 0
                measured = cells
                next = SystemClock.elapsedRealtime() + PERIOD_MS * (if (missing > 2) 5 else 1)
            }
            delay(1_000)
        }
    }

    private suspend fun measureOnce(context: Context, shizuku: ShizukuBridge, carriers: () -> List<Carrier>): Failure? {
        _measuring.value = true
        return try {
            withContext(Dispatchers.IO) { record(context, shizuku, carriers) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "measurement failed", e)
            Failure.NO_RECORDING
        } finally {
            _measuring.value = false
        }
    }

    private suspend fun record(context: Context, shizuku: ShizukuBridge, current: () -> List<Carrier>): Failure? = coroutineScope {
        val process = shizuku.stream("sh", "-c", RECORD) ?: return@coroutineScope Failure.NO_RECORDING
        val files = ArrayList<String>()
        var folder: String? = null
        var busy = false
        var before = emptyList<Carrier>()
        try {
            process.inputStream.bufferedReader().forEachLine { line ->
                when {
                    line == "BUSY" -> busy = true
                    line.startsWith("REC ") -> {
                        folder = line.removePrefix("REC ")
                        before = current()
                        launch {
                            // Without the download there is only less to measure.
                            try { makeTraffic(context) } catch (e: SecurityException) { Log.w(TAG, "no test download", e) }
                        }
                    }
                    line.startsWith("FILE ") -> files += line.removePrefix("FILE ")
                }
            }
            if (busy) return@coroutineScope Failure.LOGGER_BUSY
            if (files.isEmpty()) return@coroutineScope Failure.NO_RECORDING
            val after = current()
            val mimo = MtkMimo()
            for (file in files) {
                val cat = shizuku.stream("cat", file) ?: continue
                try {
                    MtkModemLog.read(cat.inputStream, mimo::feed)
                } finally {
                    cat.destroy()
                }
            }
            val measured = mimo.carriers()
            Log.i(TAG, "records ${mimo.records}, rejected ${mimo.rejected}, carriers $measured")
            val now = System.currentTimeMillis()
            publish(measured.mapNotNull { MimoReading.of(it, before, after, now) })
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
            val until = SystemClock.elapsedRealtime() + RECORD_SECONDS * 1_000
            runCatching {
                val conn = network.openConnection(URL("https://speed.cloudflare.com/__down?bytes=$DOWNLOAD_BYTES")) as HttpURLConnection
                conn.connectTimeout = 2_000
                conn.readTimeout = 2_000
                try {
                    val buffer = ByteArray(1 shl 16)
                    conn.inputStream.use { input ->
                        while (isActive && SystemClock.elapsedRealtime() < until && input.read(buffer) >= 0) Unit
                    }
                } finally {
                    conn.disconnect()
                }
            }.onFailure { Log.i(TAG, "test download: ${it.message}") }
        }
    }

    /** Runs [block] on the mobile network, also while the phone is on Wi-Fi; not at all when mobile data is off. */
    private suspend fun withMobileNetwork(context: Context, block: suspend CoroutineScope.(Network) -> Unit) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val active = cm.activeNetwork
        if (cm.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) {
            coroutineScope { block(active!!) }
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

    private const val TAG = "MimoMeter"
    private const val LOGGER = "com.debug.loggerui"
    private const val RECORD_SECONDS = 2
    private const val DOWNLOAD_BYTES = 1_000_000
    /** Received in a quarter of a second: enough data blocks come without a download. */
    private const val ENOUGH_BYTES = 100_000
    private const val PERIOD_MS = 60_000L
    /** Shortest time between measurements when the bands or cells change. */
    private const val AFTER_CHANGE_MS = 10_000L

    /** The logger's own interface for commands from a computer; target 2 is the modem log. */
    private const val SEND = "am broadcast -a $LOGGER.ADB_CMD -n $LOGGER/.framework.LogReceiver --ei cmd_target 2 -e cmd_name"

    /**
     * Records for [RECORD_SECONDS] and prints `REC folder` once it runs, then `FILE path` for each
     * finished file; `BUSY` when the logger already records, seen by its files growing (it sets no
     * property). Should the app die meanwhile, the detached part finds the recording still there, stops
     * the recorder and deletes it.
     */
    private val RECORD = """
        D=/data/debuglogger/mdlog1
        list() { ls "${'$'}D" 2>/dev/null | grep '^MDLog1_'; }
        size() { du -k "${'$'}1" 2>/dev/null | tail -n 1 | cut -f1; }
        old="${'$'}(list)"
        if [ -n "${'$'}old" ]; then
          a="${'$'}(size "${'$'}D")"; sleep 1
          if [ "${'$'}a" != "${'$'}(size "${'$'}D")" ]; then echo BUSY; exit; fi
        fi
        $SEND start >/dev/null 2>&1
        new=; i=0
        while [ -z "${'$'}new" ] && [ ${'$'}i -lt 32 ]; do
          sleep 0.25; i=${'$'}((i+1))
          new="${'$'}(list | while read x; do echo "${'$'}old" | grep -qxF "${'$'}x" || echo "${'$'}x"; done | head -n 1)"
        done
        if [ -z "${'$'}new" ]; then $SEND stop >/dev/null 2>&1; exit; fi
        export D new
        setsid sh -c 'sleep 20; [ -d "${'$'}D/${'$'}new" ] && $SEND stop; sleep 30; [ -d "${'$'}D/${'$'}new" ] && $SEND clear_logs_${'$'}D/${'$'}new' >/dev/null 2>&1 </dev/null &
        echo "REC ${'$'}D/${'$'}new"
        sleep $RECORD_SECONDS
        $SEND stop >/dev/null 2>&1
        a=; b=0; i=0
        while [ "${'$'}a" != "${'$'}b" ] && [ ${'$'}i -lt 20 ]; do
          a="${'$'}b"; sleep 0.7; i=${'$'}((i+1)); b="${'$'}(size "${'$'}D/${'$'}new")"
        done
        for f in "${'$'}D/${'$'}new"/*.muxz; do [ -f "${'$'}f" ] && echo "FILE ${'$'}f"; done
    """.trimIndent()
}
