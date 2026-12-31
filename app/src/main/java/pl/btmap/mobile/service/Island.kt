package pl.btmap.mobile.service

import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import androidx.compose.ui.graphics.toArgb
import org.json.JSONObject
import pl.btmap.core.LiveState
import pl.btmap.core.model.Band
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.core.radio.Operators
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.settings.Settings
import pl.btmap.mobile.ui.theme.Palettes

/** One SIM on the island. */
data class IslandSim(
    val slot: Int, val operator: String,
    /** The band that matters most: 5G when there is one, else the primary; null without service. */
    val band: String?, val bands: List<String>, val mode: String, val dbm: Int?,
    val base: Int, val on: Int, val light: Int,
)

/** What the island shows; compared to skip identical updates. */
data class IslandContent(val sims: List<IslandSim>, val signal: Boolean) {
    fun value(sim: IslandSim): String = when {
        sim.band == null && sim.dbm == null -> tr("brak", "none")
        signal -> sim.dbm?.toString()?.replace('-', '−') ?: "—"
        // Alone on the island there is room for every band.
        sims.size == 1 && sim.bands.isNotEmpty() -> sim.bands.take(3).joinToString("+")
        else -> sim.band ?: "?"
    }
}

object Island {
    /** How this phone can show an island. */
    enum class Kind {
        /** Xiaomi's own island (HyperOS 3), fed by the notification. */
        HYPER,
        /** Drawn by the app around the camera; needs "display over other apps". */
        OVERLAY,
        /** Android 16: a chip on the status bar, fed by the notification. */
        CHIP,
        /** Possible once the user allows drawing over other apps. */
        NEEDS_PERMISSION,
    }

    fun kind(context: Context): Kind = when {
        isHyperIsland(context) -> Kind.HYPER
        AndroidSettings.canDrawOverlays(context) -> Kind.OVERLAY
        canPromote(context) && !isSamsung -> Kind.CHIP
        else -> Kind.NEEDS_PERMISSION
    }

    /** Samsung says that apps may use the chip, but testers never saw one: there the app draws the island itself. */
    private val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    private var hyper: Boolean? = null

    /** HyperOS says itself whether this app's notifications may use the island. */
    private fun isHyperIsland(context: Context): Boolean {
        hyper?.let { return it }
        if (Build.MANUFACTURER.lowercase() !in setOf("xiaomi", "redmi", "poco")) return false.also { hyper = it }
        val island = runCatching {
            Class.forName("android.os.SystemProperties").getMethod("getBoolean", String::class.java, Boolean::class.java).invoke(null, "persist.sys.feature.island", false) as Boolean
        }.getOrDefault(false) || runCatching { AndroidSettings.System.getInt(context.contentResolver, "notification_focus_protocol", 0) >= 3 }.getOrDefault(false)
        val allowed = island && runCatching {
            context.contentResolver.call(Uri.parse("content://miui.statusbar.notification.public"), "canShowFocus", null, Bundle().apply { putString("package", context.packageName) })
                ?.getBoolean("canShowFocus", false)
        }.getOrNull() == true
        // Allowed later in the phone's settings: asked again until it is.
        if (allowed) hyper = true
        return allowed
    }

    private fun canPromote(context: Context): Boolean = Build.VERSION.SDK_INT >= 36 && runCatching {
        NotificationManager::class.java.getMethod("canPostPromotedNotifications").invoke(context.getSystemService(NotificationManager::class.java)) as Boolean
    }.getOrDefault(false)

    fun of(state: LiveState, settings: Settings): IslandContent {
        val all = state.snapshot.sims.filter { it.primary != null || it.issues.isNotEmpty() }
        val chosen = all.filter { settings.islandSim == -1 || it.slotIndex == settings.islandSim }.ifEmpty { all }
        return IslandContent(chosen.take(2).map { sim(state, it, settings.islandNumbers) }, settings.islandSignal)
    }

    private fun sim(state: LiveState, s: SimState, numbers: Boolean): IslandSim {
        fun name(b: Band?) = b?.let { if (numbers) it.shortName else it.label }
        val p = Palettes.of(s.operator)
        val carriers = state.carriersOf(s)
        val primary = s.primary
        val band = carriers.firstOrNull { it.rat == Rat.NR && it.band != null }?.band.let(::name) ?: name(primary?.identity?.band)
        return IslandSim(
            s.slotIndex, Operators.displayName(s.registeredPlmn ?: s.simPlmn, s.networkOperatorName), band,
            carriers.mapNotNull { name(it.band) }.ifEmpty { listOfNotNull(band) }, if (primary == null) "" else s.mode.label,
            primary?.signal?.mainDbm, p.base.toArgb(), p.on.toArgb(), p.light.toArgb(),
        )
    }

    /** Signal bars in the network's colour, as an icon. */
    private fun bars(context: Context, sim: IslandSim): Icon {
        val px = (24 * context.resources.displayMetrics.density).toInt()
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        IslandArt.bars(Canvas(bitmap), Paint(Paint.ANTI_ALIAS_FLAG), px * 0.12f, px * 0.18f, px * 0.76f / 15f, sim.dbm, sim.light, 0x40FFFFFF)
        return Icon.createWithBitmap(bitmap)
    }

    /**
     * What HyperOS reads from the notification: the two sides of the island and the text of its
     * expanded card. Format: Xiaomi's "focus notification" (param_v2).
     */
    fun hyperExtras(context: Context, c: IslandContent, title: String, text: String): Bundle {
        val left = c.sims.first()
        val right = c.sims.getOrNull(1)
        val pics = Bundle().apply {
            putParcelable("miui.focus.pic_left", bars(context, left))
            right?.let { putParcelable("miui.focus.pic_right", bars(context, it)) }
        }
        fun pic(key: String) = JSONObject().put("type", 1).put("pic", "miui.focus.pic_$key")
        fun words(value: String) = JSONObject().put("title", value).put("showHighlightColor", false)
        val area = JSONObject()
            .put("imageTextInfoLeft", JSONObject().put("type", 1).put("picInfo", pic("left")).put("textInfo", words(if (right == null) left.operator else "${left.operator} ${c.value(left)}")))
            .put(
                "imageTextInfoRight",
                if (right == null) JSONObject().put("type", 2).put("textInfo", words(c.value(left)))
                else JSONObject().put("type", 2).put("picInfo", pic("right")).put("textInfo", words("${right.operator} ${c.value(right)}")),
            )
        val island = JSONObject().put("islandProperty", 1).put("islandPriority", 1).put("bigIslandArea", area)
            .put("smallIslandArea", JSONObject().put("picInfo", pic("left")))
        val param = JSONObject()
            .put("protocol", 3).put("business", "btmap").put("updatable", true).put("ticker", title)
            .put("enableFloat", false).put("islandFirstFloat", false).put("isShowNotification", true)
            .put("baseInfo", JSONObject().put("type", 2).put("title", title).put("content", text))
            .put("param_island", island)
        return Bundle().apply {
            putString("miui.focus.param", JSONObject().put("param_v2", param).toString())
            putBundle("miui.focus.pics", pics)
        }
    }

    /** Android 16: asks for the status bar chip and gives its text. */
    fun chipExtras(c: IslandContent): Bundle = Bundle().apply {
        val sim = c.sims.first()
        putBoolean("android.requestPromotedOngoing", true)
        putString("android.shortCriticalText", if (c.sims.size == 1) "${sim.operator} ${sim.band ?: ""}".trim() else c.sims.joinToString(" ") { c.value(it) })
    }
}

/** Shapes shared by the island and its icons. */
internal object IslandArt {
    /** Four bars 15 × 13 units large at ([x], [y]), as many lit as the signal deserves. */
    fun bars(canvas: Canvas, paint: Paint, x: Float, y: Float, unit: Float, dbm: Int?, color: Int, off: Int) {
        val level = dbm?.let { pl.btmap.mobile.ui.nova.signalLevel(it) } ?: 0
        for (i in 0..3) {
            val h = (4f + 3f * i) * unit
            paint.color = if (i < level) color else off
            canvas.drawRoundRect(x + 4f * i * unit, y + 13f * unit - h, x + (4f * i + 3f) * unit, y + 13f * unit, 1.3f * unit, 1.3f * unit, paint)
        }
    }
}
