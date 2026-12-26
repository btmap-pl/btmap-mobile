package pl.btmap.mobile.ui.nova

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.osmdroid.tileprovider.ReusableBitmapDrawable
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy
import org.osmdroid.tileprovider.tilesource.XYTileSource
import java.io.InputStream

/**
 * OpenStreetMap's own tiles in the colours of the new look: the ground, roads, water and greens each
 * get their tone, so the map recedes behind the operator's colour. A plain colour matrix cannot do it:
 * inverted, the white roads of these tiles come out darker than the ground.
 *
 * It keeps the name of the original source, so tiles already on the phone are used.
 */
internal class NovaTileSource(private val dark: Boolean) : XYTileSource(
    "Mapnik", 0, 19, 256, ".png", arrayOf("https://tile.openstreetmap.org/"), "© OpenStreetMap contributors",
    TileSourcePolicy(
        2,
        TileSourcePolicy.FLAG_NO_BULK or TileSourcePolicy.FLAG_NO_PREVENTIVE or
            TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL or TileSourcePolicy.FLAG_USER_AGENT_NORMALIZED,
    ),
) {
    override fun getDrawable(aFilePath: String?): Drawable? = super.getDrawable(aFilePath)?.let(::recolour)
    override fun getDrawable(aFileInputStream: InputStream?): Drawable? = super.getDrawable(aFileInputStream)?.let(::recolour)

    private fun recolour(tile: Drawable): Drawable {
        val source = (tile as? BitmapDrawable)?.bitmap ?: return tile
        val w = source.width
        val h = source.height
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)
        val table = if (dark) DARK else LIGHT
        for (i in px.indices) {
            val c = px[i]
            px[i] = table[(c shr 18 and 0x3F shl 12) or (c shr 10 and 0x3F shl 6) or (c shr 2 and 0x3F)]
        }
        return ReusableBitmapDrawable(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, w, 0, 0, w, h) })
    }

    private companion object {
        val DARK by lazy { table(::darkOf) }
        val LIGHT by lazy { table(::lightOf) }

        /** The new colour for every old one, at 6 bits per channel. */
        fun table(of: (Float, Float, Float) -> Int) = IntArray(1 shl 18) { i ->
            fun ch(v: Int) = (v and 0x3F) * 255f / 63f
            of(ch(i shr 12), ch(i shr 6), ch(i))
        }

        fun mix(stops: FloatArray, tones: IntArray, v: Float): Int {
            var k = 0
            while (k < stops.size - 2 && v > stops[k + 1]) k++
            val t = ((v - stops[k]) / (stops[k + 1] - stops[k])).coerceIn(0f, 1f)
            fun part(shift: Int): Int {
                val a = tones[k] shr shift and 0xFF
                val b = tones[k + 1] shr shift and 0xFF
                return (a + (b - a) * t).toInt() shl shift
            }
            return 0xFF000000.toInt() or part(16) or part(8) or part(0)
        }

        fun luma(r: Float, g: Float, b: Float) = 0.299f * r + 0.587f * g + 0.114f * b

        // Darkness of the original → the new tone: labels bright, buildings a shade above the ground, roads above both.
        val D_STOPS = floatArrayOf(0f, 90f, 170f, 205f, 222f, 238f, 246f, 255f)
        val D_GREY = intArrayOf(0xD9D8E2, 0x8B8A98, 0x3A3A46, 0x24242C, 0x18181E, 0x111116, 0x1C1C23, 0x34343F)
        val D_WATER = intArrayOf(0xA9C6E4, 0x6F93B8, 0x27476B, 0x1A304B, 0x1A304B, 0x1B324E, 0x1F3957, 0x2B4A6E)
        val D_GREEN = intArrayOf(0xB9D6C4, 0x6D8F7B, 0x1D3127, 0x182A21, 0x15231C, 0x131E19, 0x17251E, 0x22342B)

        fun darkOf(r: Float, g: Float, b: Float): Int {
            val l = luma(r, g, b)
            return when {
                b - r > 18 && b >= g - 4 -> mix(D_STOPS, D_WATER, l)
                g - r > 12 && g - b > 10 -> mix(D_STOPS, D_GREEN, l)
                // Main roads are pink to yellow in the original.
                r - b > 34 && r > 215 -> mix(floatArrayOf(150f, 200f, 245f), intArrayOf(0x6A6A7C, 0x5C5C6D, 0x484857), l)
                else -> mix(D_STOPS, D_GREY, l)
            }
        }

        val L_STOPS = floatArrayOf(0f, 90f, 170f, 205f, 222f, 238f, 246f, 255f)
        val L_GREY = intArrayOf(0x4B4958, 0x7E7C8C, 0xC4C1CF, 0xDAD7E3, 0xE4E1EC, 0xECEAF2, 0xF3F1F8, 0xFFFFFF)
        val L_WATER = intArrayOf(0x3C638C, 0x6D92B8, 0xA9C9E8, 0xBFD9F2, 0xC6DEF4, 0xD0E4F6, 0xDCEBF9, 0xF2F8FE)
        val L_GREEN = intArrayOf(0x3D5E4B, 0x739480, 0xBAD8C6, 0xCDE5D6, 0xD6EADD, 0xDDEEE3, 0xE6F3EA, 0xF6FBF8)

        fun lightOf(r: Float, g: Float, b: Float): Int {
            val l = luma(r, g, b)
            return when {
                b - r > 18 && b >= g - 4 -> mix(L_STOPS, L_WATER, l)
                g - r > 12 && g - b > 10 -> mix(L_STOPS, L_GREEN, l)
                r - b > 34 && r > 215 -> mix(floatArrayOf(150f, 200f, 245f), intArrayOf(0xCBC7D8, 0xDAD6E4, 0xF7F5FB), l)
                else -> mix(L_STOPS, L_GREY, l)
            }
        }
    }
}
