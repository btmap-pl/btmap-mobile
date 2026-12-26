package pl.btmap.mobile.service

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import pl.btmap.mobile.R

/**
 * The black pill around the camera: a network on each side with its signal and band. When a band
 * changes it takes the network's colour for a moment and says from what to what.
 *
 * A plain view, not Compose: it lives in a window of its own for hours.
 */
class IslandView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val bold = ResourcesCompat.getFont(context, R.font.manrope_bold)
    private val medium = ResourcesCompat.getFont(context, R.font.manrope_semibold)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13.5f * d; fontFeatureSettings = "tnum" }

    var content: IslandContent? = null
        set(value) { if (field != value) { field = value; requestLayout(); invalidate() } }

    /** Room left for the camera, in pixels. */
    var gap = (30 * d).toInt()
        set(value) { if (field != value) { field = value; requestLayout() } }

    /** Lower on phones whose status bar is. */
    var tall = (HEIGHT_DP * d).toInt()
        set(value) { if (field != value) { field = value; requestLayout() } }

    /** Draws the camera too, for the picture in the settings. */
    var lens = false

    private class Flash(val sim: IslandSim, val from: String, val to: String)
    private var flash: Flash? = null
    private var tint = 0f
    private var animator: ValueAnimator? = null
    private val endFlash = Runnable { run(0f) { flash = null; requestLayout() } }

    fun flash(sim: IslandSim, from: String, to: String) {
        flash = Flash(sim, from, to)
        requestLayout()
        run(1f) {}
        removeCallbacks(endFlash)
        postDelayed(endFlash, FLASH_MS)
    }

    private fun run(to: Float, done: () -> Unit) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(tint, to).apply {
            duration = 280
            interpolator = PathInterpolator(0.2f, 0.8f, 0.2f, 1f)
            addUpdateListener { tint = it.animatedValue as Float; invalidate(); if (tint == to) done() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(endFlash)
        animator?.cancel()
        flash = null
        tint = 0f
    }

    private fun width(text: String, name: Boolean): Float { words.typeface = if (name) bold else medium; return words.measureText(text) }

    private val barsWidth = 15 * d
    private val space = 6 * d

    /** The two sides: what stands left and right of the camera. */
    private fun sides(): Pair<Float, Float> {
        flash?.let { f -> return barsWidth + space + width(f.sim.operator, true) to width("${f.from} › ${f.to}", true) }
        val c = content ?: return 0f to 0f
        val a = c.sims.firstOrNull() ?: return 0f to 0f
        val b = c.sims.getOrNull(1)
        fun full(s: IslandSim) = barsWidth + space + width(s.operator, true) + space + width(c.value(s), false)
        return if (b == null) barsWidth + space + width(a.operator, true) to width(c.value(a), false) else full(a) to full(b)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val (l, r) = sides()
        setMeasuredDimension((2 * (maxOf(l, r) + 14 * d) + gap + 8 * d).toInt(), tall)
    }

    override fun onDraw(canvas: Canvas) {
        val c = content ?: return
        val a = c.sims.firstOrNull() ?: return
        val h = height.toFloat()
        val f = flash
        fill.color = ColorUtils.blendARGB(0xFF000000.toInt(), f?.sim?.base ?: 0xFF000000.toInt(), tint)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, h / 2, h / 2, fill)
        if (lens) {
            fill.color = 0xFF0B0B12.toInt(); canvas.drawCircle(width / 2f, h / 2, 9 * d, fill)
            fill.color = 0xFF1B2140.toInt(); canvas.drawCircle(width / 2f, h / 2, 4.5f * d, fill)
        }
        val base = h / 2 - (words.descent() + words.ascent()) / 2
        val barsTop = h / 2 - 6.5f * d
        val left = 14 * d
        val right = width - 14 * d
        fun say(text: String, x: Float, name: Boolean, color: Int): Float {
            words.typeface = if (name) bold else medium
            words.color = color
            canvas.drawText(text, x, base, words)
            return words.measureText(text)
        }
        if (f != null) {
            IslandArt.bars(canvas, fill, left, barsTop, d, f.sim.dbm, f.sim.on, ColorUtils.setAlphaComponent(f.sim.on, 0x50))
            say(f.sim.operator, left + barsWidth + space, true, f.sim.on)
            val change = "${f.from} › ${f.to}"
            say(change, right - width(change, true), true, f.sim.on)
            return
        }
        IslandArt.bars(canvas, fill, left, barsTop, d, a.dbm, a.light, OFF)
        val x = left + barsWidth + space
        val nameWidth = say(a.operator, x, true, a.light)
        val b = c.sims.getOrNull(1)
        if (b == null) {
            say(c.value(a), right - width(c.value(a), false), false, QUIET)
            return
        }
        say(c.value(a), x + nameWidth + space, false, QUIET)
        IslandArt.bars(canvas, fill, right - barsWidth, barsTop, d, b.dbm, b.light, OFF)
        val valueX = right - barsWidth - space - width(c.value(b), false)
        say(c.value(b), valueX, false, QUIET)
        say(b.operator, valueX - space - width(b.operator, true), true, b.light)
    }

    companion object {
        const val HEIGHT_DP = 34
        private const val FLASH_MS = 2_600L
        private const val OFF = 0x4DFFFFFF
        private const val QUIET = 0xFFD5D4DE.toInt()
    }
}
