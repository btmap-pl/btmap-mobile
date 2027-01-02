package pl.btmap.mobile.settings

import android.content.SharedPreferences

/** What stands for a station on the map: the same four looks as on btmap.pl. */
enum class MarkerShape { DOTS, PINS, LABELS, SIGNS }

enum class MarkerSize(val scale: Float) { SMALL(0.78f), NORMAL(1f), LARGE(1.3f) }

/** Text by a dot or a pin, and on a label: the station's number, or the number and the network. */
enum class MarkerText { NONE, ID, FULL }

/** The look of stations on the map, chosen in Settings. */
data class MarkerStyle(
    /** null = what the look of the app has always had: pins in the new one, dots in the older two. */
    val shape: MarkerShape? = null,
    val size: MarkerSize = MarkerSize.NORMAL,
    val text: MarkerText = MarkerText.NONE,
    /** Signs: the colour says whether the station is confirmed, instead of the network's logo. */
    val signState: Boolean = false,
    val signNumber: Boolean = true,
    val signBands: Boolean = true,
    /** Thicker outlines, easier to see on the map. */
    val contrast: Boolean = false,
) {
    fun shapeIn(nova: Boolean): MarkerShape = shape ?: if (nova) MarkerShape.PINS else MarkerShape.DOTS

    fun write(prefs: SharedPreferences.Editor) {
        if (shape == null) prefs.remove("markerShape") else prefs.putString("markerShape", shape.name)
        prefs.putString("markerSize", size.name).putString("markerText", text.name).putBoolean("markerContrast", contrast)
            .putBoolean("signState", signState).putBoolean("signNumber", signNumber).putBoolean("signBands", signBands)
    }

    companion object {
        fun read(prefs: SharedPreferences): MarkerStyle {
            val d = MarkerStyle()
            fun name(key: String) = prefs.getString(key, null)
            return MarkerStyle(
                shape = MarkerShape.entries.firstOrNull { it.name == name("markerShape") },
                size = MarkerSize.entries.firstOrNull { it.name == name("markerSize") } ?: d.size,
                text = MarkerText.entries.firstOrNull { it.name == name("markerText") } ?: d.text,
                signState = prefs.getBoolean("signState", d.signState),
                signNumber = prefs.getBoolean("signNumber", d.signNumber),
                signBands = prefs.getBoolean("signBands", d.signBands),
                contrast = prefs.getBoolean("markerContrast", d.contrast),
            )
        }
    }
}
