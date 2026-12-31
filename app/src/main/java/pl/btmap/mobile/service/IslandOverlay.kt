package pl.btmap.mobile.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import pl.btmap.mobile.MainActivity
import kotlin.math.abs

/** How the user wants the island: [flash] on a band change, [below] the status bar, [large]. */
data class IslandLook(val flash: Boolean, val below: Boolean, val large: Boolean)

/**
 * Keeps [IslandView] on top of other apps while BTMap works in the background. Gone in landscape and
 * whenever the app in front hides the status bar (films, games). Main thread only.
 */
class IslandOverlay(private val context: Context) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var view: IslandView? = null
    private var bands: Map<Int, Pair<String, String?>> = emptyMap()

    private var look: IslandLook? = null

    fun show(content: IslandContent, look: IslandLook) {
        if (content.sims.isEmpty()) return hide()
        // Another place or size: a new window.
        if (this.look?.let { it.below != look.below || it.large != look.large } == true) hide()
        this.look = look
        val v = view ?: attach(content, look) ?: return
        v.content = content
        // A band that changed within the same network; nothing to say when one of them is unknown.
        content.sims.forEach { sim ->
            val (operator, before) = bands[sim.slot] ?: return@forEach
            if (look.flash && operator == sim.operator && before != null && sim.band != null && before != sim.band) v.flash(sim, before, sim.band)
        }
        bands = content.sims.associate { it.slot to (it.operator to it.band) }
    }

    fun hide() {
        view?.let { runCatching { windows.removeView(it) } }
        view = null
        bands = emptyMap()
    }

    @SuppressLint("ClickableViewAccessibility")
    @Suppress("DEPRECATION")
    private fun attach(content: IslandContent, look: IslandLook): IslandView? {
        val d = context.resources.displayMetrics.density
        val camera = if (look.below) null else camera()
        val v = IslandView(context).apply {
            this.content = content
            large = look.large
            holdsCamera = camera != null
            gap = if (camera != null) camera.width() + (6 * d).toInt() else (10 * d).toInt()
            // High enough to hold the camera, when it is there.
            if (camera != null) tall = maxOf(tall, minOf(camera.width() + (4 * d).toInt(), (IslandView.LARGE_DP * d).toInt()))
            // In the status bar without a camera to hold, it covers nothing below the bar.
            else if (!look.below) statusBar().takeIf { it > 0 }?.let { tall = (it - 2 * d).toInt().coerceIn((21 * d).toInt(), tall) }
            setOnClickListener {
                runCatching { context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            }
        }
        val screen = Point().also { windows.defaultDisplay.getRealSize(it) }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            title = "BTMap"
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            x = camera?.let { it.centerX() - screen.x / 2 } ?: 0
            y = when {
                look.below -> maxOf(statusBar(), (24 * d).toInt()) + (3 * d).toInt()
                camera != null -> (camera.centerY() - v.tall / 2).coerceAtLeast((2 * d).toInt())
                else -> d.toInt()
            }
        }
        fun visible(bars: Boolean) {
            val portrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            v.visibility = if (bars && portrait) View.VISIBLE else View.INVISIBLE
        }
        if (Build.VERSION.SDK_INT >= 30) v.setOnApplyWindowInsetsListener { _, insets -> visible(insets.isVisible(WindowInsets.Type.statusBars())); insets }
        else v.setOnSystemUiVisibilityChangeListener { flags -> visible(flags and View.SYSTEM_UI_FLAG_FULLSCREEN == 0) }
        // The permission can be taken back at any moment.
        return if (runCatching { windows.addView(v, params) }.isSuccess) v.also { view = it } else null
    }

    private fun statusBar(): Int =
        context.resources.getIdentifier("status_bar_height", "dimen", "android").let { if (it != 0) context.resources.getDimensionPixelSize(it) else 0 }

    /** The camera hole when it is in the middle of the top edge; one in a corner does not hold an island. */
    private fun camera(): Rect? {
        if (Build.VERSION.SDK_INT < 29) return null
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val size = Point().also { @Suppress("DEPRECATION") display.getRealSize(it) }
        return display.cutout?.boundingRectTop?.takeIf { !it.isEmpty && abs(it.centerX() - size.x / 2) < size.x / 10 && it.width() < size.x / 3 }
    }
}
