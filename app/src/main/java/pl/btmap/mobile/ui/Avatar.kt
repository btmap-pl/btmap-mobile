package pl.btmap.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import coil.compose.AsyncImage

/**
 * A user's profile photo. Without one, while it loads and when it cannot be loaded (no network),
 * [fallback] is there instead.
 */
@Composable
internal fun Avatar(photo: String?, size: Dp, background: Color, shape: Shape = CircleShape, fallback: @Composable () -> Unit) {
    val account = rememberAccount()
    var shown by remember(photo) { mutableStateOf(false) }
    Box(Modifier.size(size).clip(shape).background(background), contentAlignment = Alignment.Center) {
        if (!shown) fallback()
        if (photo != null) AsyncImage(
            account.absoluteUrl(photo), null, Modifier.fillMaxSize(),
            onSuccess = { shown = true }, onError = { shown = false }, contentScale = ContentScale.Crop,
        )
    }
}

/** A user's profile photo, or the first letter of their [nick]. */
@Composable
internal fun Avatar(nick: String, photo: String?, size: Dp, background: Color, letter: Color, style: TextStyle) =
    Avatar(photo, size, background) { Text(nick.take(1).uppercase(), style = style, fontWeight = FontWeight.Black, color = letter) }
