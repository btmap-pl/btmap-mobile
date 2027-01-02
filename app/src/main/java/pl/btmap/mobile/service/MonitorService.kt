package pl.btmap.mobile.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import pl.btmap.core.BtmapCore
import pl.btmap.core.PowerMode
import pl.btmap.mobile.BtmapApp
import pl.btmap.mobile.MainActivity
import pl.btmap.mobile.R
import pl.btmap.mobile.i18n.tr

/**
 * Keeps the core running while the app is not on screen and shows the current bands and station
 * in a silent, ongoing notification.
 *
 * Battery: the service only picks the power mode. With the screen off the core drops to
 * [PowerMode.IDLE] (no own GPS, sparse polling, no wake lock), unless the user chose to measure
 * without limits; the notification is rebuilt only when its text changes.
 */
class MonitorService : Service() {

    private val core: BtmapCore get() = (application as BtmapApp).core
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var notifications: NotificationManager
    /** What the notification shows; [on]: with the button that turns the island off. */
    private data class Shown(val content: NotificationContent, val island: IslandContent?, val on: Boolean)
    private var last: Shown? = null
    private val island by lazy { IslandOverlay(this) }
    private val collecting = java.util.concurrent.atomic.AtomicBoolean(false)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            updateMode()
        }
    }

    override fun onCreate() {
        super.onCreate()
        notifications = getSystemService(NotificationManager::class.java)
        ensureChannel()
        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Stops until the app is opened again; opening it starts monitoring in the background again.
            stopSelf()
            if (!uiVisible) core.stop()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_ISLAND_OFF) (application as BtmapApp).settings.update { it.copy(island = false) }
        val on = (application as BtmapApp).settings.settings.value.island
        // Started again each time the app is opened: what the notification says stays.
        val initial = last?.let { if (on) it else it.copy(island = null, on = false) }
            ?: Shown(NotificationContent("BTMap", tr("Uruchamiam monitor sieci…", "Starting the network monitor…"), emptyList()), null, on)
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, build(initial), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: RuntimeException) {
            // Android 14+ refuses a location service started while the app is in the background
            // (e.g. a sticky restart). It starts again the next time the app is opened.
            stopSelf()
            return START_NOT_STICKY
        }
        last = initial
        if (!core.hasPermissions()) {
            stopSelf()
            return START_NOT_STICKY
        }
        core.start()
        updateMode()
        if (collecting.compareAndSet(false, true)) {
            scope.launch {
                combine(core.samples, (application as BtmapApp).settings.settings) { state, settings ->
                    // The island drawn by the app is not part of the notification.
                    val fed = settings.island && Island.kind(this@MonitorService).let { it == Island.Kind.HYPER || it == Island.Kind.CHIP }
                    Shown(NotificationText.from(state, settings), if (fed) Island.of(state, settings).takeIf { it.sims.isNotEmpty() } else null, settings.island)
                }
                    .distinctUntilChanged()
                    .collect { shown ->
                        if (shown != last) {
                            last = shown
                            notifications.notify(NOTIFICATION_ID, build(shown))
                        }
                    }
            }
            scope.launch(Dispatchers.Main) {
                combine(core.samples, (application as BtmapApp).settings.settings, uiShown) { state, settings, shown ->
                    if (settings.island && !shown && Island.kind(this@MonitorService) == Island.Kind.OVERLAY) Island.of(state, settings) to IslandLook(settings.islandFlash, settings.islandBelow, settings.islandLarge) else null
                }
                    .distinctUntilChanged()
                    .collect { if (it == null) island.hide() else island.show(it.first, it.second) }
            }
        }
        // Restarted by the system after being killed for memory.
        return START_STICKY
    }

    private fun updateMode() {
        val mode = PowerMode.of(
            onScreen = uiVisible,
            screenOn = getSystemService(PowerManager::class.java).isInteractive,
            full = (application as BtmapApp).settings.settings.value.backgroundFull,
        )
        core.setMode(mode)
        keepAwake(mode == PowerMode.FULL)
    }

    /** Without it the CPU sleeps when the screen goes off, and with it the timer that asks for measurements. */
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "btmap:measure").apply { setReferenceCounted(false) } }

    /** Held for as long as the user wants measurements without limits: a timeout would cut a route short. */
    @android.annotation.SuppressLint("WakelockTimeout")
    private fun keepAwake(on: Boolean) {
        if (on) awake.acquire() else if (awake.isHeld) awake.release()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenReceiver) }
        scope.cancel()
        keepAwake(false)
        island.hide()
        instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (notifications.getNotificationChannel(CHANNEL_ID) != null) return
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, tr("Monitor sieci", "Network monitor"), NotificationManager.IMPORTANCE_LOW).apply {
                description = tr("Aktualne pasma i stacja, gdy BTMap działa w tle", "Current bands and station while BTMap runs in the background")
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            },
        )
    }

    private fun build(shown: Shown): Notification {
        val (content, island, on) = shown
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, MonitorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_btmap)
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setSubText(content.header)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setColor(0xFF176F5B.toInt())
            .addAction(0, tr("Zatrzymaj", "Stop"), stop)
        if (on) {
            builder.addAction(
                0, tr("Wyłącz wyspę", "Turn the island off"),
                PendingIntent.getService(this, 2, Intent(this, MonitorService::class.java).setAction(ACTION_ISLAND_OFF), PendingIntent.FLAG_IMMUTABLE),
            )
        }
        val chip = island != null && Island.kind(this) == Island.Kind.CHIP
        if (island != null) {
            val extra = if (chip) Island.chipExtras(island) else Island.hyperExtras(this, island, content.title, content.text)
            builder.addExtras(extra)
        }
        // Android 16 gives the chip only to a few styles; the list of lines is not one of them.
        if (chip) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(content.lines.ifEmpty { listOf(content.text) }.joinToString("\n")))
        } else if (content.lines.size > 1) {
            builder.setStyle(
                NotificationCompat.InboxStyle().also { style -> content.lines.forEach(style::addLine) },
            )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(content.text))
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "monitor"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "pl.btmap.mobile.STOP"
        private const val ACTION_ISLAND_OFF = "pl.btmap.mobile.ISLAND_OFF"
        private val uiShown = MutableStateFlow(false)

        @Volatile private var instance: MonitorService? = null

        /** Set by the activity; LIVE mode while the app is on screen. */
        @Volatile var uiVisible: Boolean = false
            set(value) {
                field = value
                uiShown.value = value
                instance?.updateMode()
            }

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, MonitorService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MonitorService::class.java))
        }
    }

    init {
        instance = this
    }
}
