package pl.btmap.mobile.tools

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pl.btmap.core.diag.MimoCarrier
import pl.btmap.core.diag.MtkMimo
import pl.btmap.core.diag.MtkModemLog
import pl.btmap.core.model.Band
import pl.btmap.core.model.Carrier
import java.net.HttpURLConnection
import java.net.URL

/**
 * Measures MIMO on phones with a MediaTek modem, without root: asks the phone's own DebugLoggerUI
 * (the logger opened from MediaTek's service menu) for a few seconds of modem recording, reads the
 * layers out of it ([MtkMimo]) and deletes it. Shizuku's shell identity holds the permission that
 * app asks of its callers, and may read the folder it records to.
 *
 * The network uses MIMO only while data flows, so a small download over mobile data runs meanwhile.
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

    enum class Step { STARTING, RECORDING, READING }

    sealed interface State {
        data object Idle : State
        data class Running(val step: Step) : State
        /** The measured carriers, each with its band when that is certain. */
        data class Done(val carriers: List<Pair<MimoCarrier, Band?>>, val at: Long) : State
        data class Failed(val reason: Failure) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Needs the package named in the manifest's `<queries>` (Android 11+). */
    fun isSupported(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(LOGGER, 0) }.isSuccess

    /** [carriers] gives the data SIM's carriers of the moment, to name the bands. */
    suspend fun measure(context: Context, shizuku: ShizukuBridge, carriers: () -> List<Carrier>) {
        if (_state.value is State.Running) return
        _state.value = State.Running(Step.STARTING)
        _state.value = try {
            withContext(Dispatchers.IO) { run(context.applicationContext, shizuku, carriers) }
        } catch (e: CancellationException) {
            _state.value = State.Idle
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "measurement failed", e)
            State.Failed(Failure.NO_RECORDING)
        }
    }

    private suspend fun run(context: Context, shizuku: ShizukuBridge, current: () -> List<Carrier>): State = coroutineScope {
        val process = shizuku.stream("sh", "-c", RECORD) ?: return@coroutineScope State.Failed(Failure.NO_RECORDING)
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
                        _state.value = State.Running(Step.RECORDING)
                        launch {
                            // Without the download there is only less to measure.
                            try { makeTraffic(context) } catch (e: SecurityException) { Log.w(TAG, "no test download", e) }
                        }
                    }
                    line.startsWith("FILE ") -> files += line.removePrefix("FILE ")
                }
            }
            if (busy) return@coroutineScope State.Failed(Failure.LOGGER_BUSY)
            if (files.isEmpty()) return@coroutineScope State.Failed(Failure.NO_RECORDING)
            val after = current()
            _state.value = State.Running(Step.READING)
            val mimo = MtkMimo()
            for (file in files) {
                val cat = shizuku.stream("cat", file) ?: continue
                try {
                    MtkModemLog.read(cat.inputStream, mimo::feed)
                } finally {
                    cat.destroy()
                }
            }
            val carriers = mimo.carriers()
            Log.i(TAG, "records ${mimo.records}, rejected ${mimo.rejected}, carriers $carriers")
            if (carriers.isEmpty()) State.Failed(Failure.NO_DATA) else State.Done(carriers.map { it to it.bandIn(before, after) }, System.currentTimeMillis())
        } finally {
            process.destroy()
            folder?.let { shizuku.exec("sh", "-c", "$SEND clear_logs_$it >/dev/null 2>&1") }
        }
    }

    /** Up to [STREAMS] × [STREAM_BYTES] over mobile data, thrown away, for as long as the recording runs. */
    private suspend fun makeTraffic(context: Context) = withMobileNetwork(context) { network ->
        val until = System.currentTimeMillis() + RECORD_SECONDS * 1_000
        repeat(STREAMS) {
            launch(Dispatchers.IO) {
                runCatching {
                    val conn = network.openConnection(URL("https://speed.cloudflare.com/__down?bytes=$STREAM_BYTES")) as HttpURLConnection
                    conn.connectTimeout = 3_000
                    conn.readTimeout = 3_000
                    try {
                        val buffer = ByteArray(1 shl 16)
                        conn.inputStream.use { input ->
                            while (isActive && System.currentTimeMillis() < until && input.read(buffer) >= 0) Unit
                        }
                    } finally {
                        conn.disconnect()
                    }
                }.onFailure { Log.i(TAG, "test download: ${it.message}") }
            }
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
    private const val RECORD_SECONDS = 4
    private const val STREAMS = 3
    private const val STREAM_BYTES = 4_000_000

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
