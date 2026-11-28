package hu.kepnezegeto

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/** Lebegő / osztott ablakban fut-e az app (a MainActivity frissíti). */
object WindowMode {
    var inMultiWindow by mutableStateOf(false)
}

/**
 * Lebegő (szabadon mozgatható) ablak-e. Osztott képernyőn az ablak a kijelző
 * teljes szélességét vagy magasságát kitölti, lebegő ablakban egyiket sem.
 */
fun Activity.isFloatingWindow(): Boolean {
    if (!isInMultiWindowMode) return false
    val bounds = windowManager.currentWindowMetrics.bounds
    val max = windowManager.maximumWindowMetrics.bounds
    return bounds.width() < max.width() && bounds.height() < max.height()
}

/**
 * Lebegő ablakban váltás álló és fekvő ablak között. Teljes képernyőn
 * nem látszik, ott a telefon forgatása dönt.
 */
@Composable
fun OrientationToggleButton(tint: Color = LocalContentColor.current) {
    if (!WindowMode.inMultiWindow) return
    val activity = LocalContext.current.findActivity() ?: return
    val configuration = LocalConfiguration.current
    // Osztott képernyőn nem kérünk rögzített tájolást: ott a csúszka dönt.
    if (!activity.isFloatingWindow()) return
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    IconButton(onClick = {
        activity.requestedOrientation =
            if (landscape) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }) {
        Icon(
            Icons.Filled.ScreenRotation,
            contentDescription = if (landscape) "Álló ablak" else "Fekvő ablak",
            tint = tint,
        )
    }
}
