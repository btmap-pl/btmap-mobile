package pl.btmap.mobile.tools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Connection to Shizuku (https://shizuku.rikka.app): a user-installed service that lets an app run
 * shell-level commands after the user authorises it. BTMap uses it to grant itself
 * `android.permission.DUMP` — the same one-time `pm grant` that otherwise needs a computer — so
 * carrier aggregation is read from the modem.
 *
 * On a rooted phone the same shell commands can run through `su` instead ([RootShell]), for users
 * whose Shizuku does not work. Binder calls (band locking) still need Shizuku.
 */
class ShizukuBridge(context: Context) {

    enum class Status {
        /** Shizuku app not installed. */
        NOT_INSTALLED,
        /** Installed, but its service is not started (needs wireless debugging, adb or root once). */
        NOT_RUNNING,
        /** Running; BTMap is not authorised in Shizuku yet. */
        NO_PERMISSION,
        /** Authorised: Shizuku can be used. */
        READY,
    }

    private val appContext = context.applicationContext
    private val _status = MutableStateFlow(compute())
    val status: StateFlow<Status> = _status.asStateFlow()

    /** Root is switched on in settings and BTMap was allowed by the root manager. */
    private val _rootActive = MutableStateFlow(false)
    val rootActive: StateFlow<Boolean> = _rootActive.asStateFlow()

    /** Asks for root (shows the root manager's prompt); false when denied or not rooted. */
    suspend fun enableRoot(): Boolean = withContext(Dispatchers.IO) {
        val granted = RootShell.request()
        _rootActive.value = granted
        granted
    }

    fun disableRoot() {
        _rootActive.value = false
    }

    /** Shizuku (authorised) can make binder calls; root alone cannot. */
    val binderAvailable: Boolean get() = _status.value == Status.READY

    private val binderReceived = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDead = Shizuku.OnBinderDeadListener { refresh() }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    init {
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permissionResult)
    }

    fun refresh() {
        _status.value = compute()
    }

    private fun compute(): Status {
        // A service that answers is there, whatever the package manager lets us see.
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) return if (isInstalled()) Status.NOT_RUNNING else Status.NOT_INSTALLED
        val granted = runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (granted) Status.READY else Status.NO_PERMISSION
    }

    /** Needs the package named in the manifest's `<queries>` (Android 11+). */
    private fun isInstalled(): Boolean = runCatching {
        appContext.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    }.getOrDefault(false)

    /** Shows Shizuku's own "allow BTMap?" dialog. */
    fun requestPermission() {
        if (runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            runCatching { Shizuku.requestPermission(REQUEST_CODE) }
        }
        refresh()
    }

    /** Opens the Shizuku app (to start its service). */
    fun openShizuku(context: Context) {
        context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)?.let { context.startActivity(it) }
    }

    val hasDump: Boolean
        get() = appContext.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED

    /** Grants BTMap `android.permission.DUMP` through Shizuku. Returns true on success. */
    suspend fun grantDump(): Boolean = withContext(Dispatchers.IO) {
        if (hasDump) return@withContext true
        if (_status.value != Status.READY && !_rootActive.value) return@withContext false
        run("pm", "grant", appContext.packageName, Manifest.permission.DUMP) == 0 && hasDump
    }

    /** Lets BTMap display over other apps (the island), as the switch in the phone's settings does. */
    suspend fun allowOverlay(): Boolean = withContext(Dispatchers.IO) {
        exec("appops", "set", appContext.packageName, "SYSTEM_ALERT_WINDOW", "allow").first == 0 &&
            android.provider.Settings.canDrawOverlays(appContext)
    }

    /**
     * Runs a command with Shizuku's (shell) identity. `Shizuku.newProcess` is not public API in
     * Shizuku 13 but is still the supported way for short commands; it is called reflectively.
     */
    private fun run(vararg command: String): Int = exec(*command).first

    /** Runs a shell command through root (when on) or Shizuku; returns exit code and output (-1 on failure). */
    fun exec(vararg command: String): Pair<Int, String> =
        if (_rootActive.value) RootShell.exec(*command) else shizukuExec(*command)

    /**
     * Starts a command that keeps writing (a log reader) through root (when on) or Shizuku; null when
     * neither is available. The caller reads its output and destroys it.
     */
    fun stream(vararg command: String): Process? = when {
        _rootActive.value -> RootShell.stream(*command)
        _status.value == Status.READY -> runCatching { newProcess(*command) }.getOrNull()
        else -> null
    }

    private fun newProcess(vararg command: String): Process {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        ).apply { isAccessible = true }
        return method.invoke(null, arrayOf(*command), null, null) as Process
    }

    private fun shizukuExec(vararg command: String): Pair<Int, String> = runCatching {
        val process = newProcess(*command)
        val out = process.inputStream.bufferedReader().readText() + process.errorStream.bufferedReader().readText()
        process.waitFor() to out
    }.getOrDefault(-1 to "")

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val REQUEST_CODE = 4_2_1
    }
}
