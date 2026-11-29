package hu.kepnezegeto

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.util.DisplayMetrics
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
 * Lebegő (szabadon mozgatható) ablak-e, szemben az osztott képernyővel.
 *
 * Elsőként az Android saját ablakmód-jelzését nézzük (a konfiguráció
 * szöveges alakjában: "mWindowingMode=freeform" lebegő ablak,
 * "multi-window" vagy "split-screen" osztott képernyő). Ha ez hiányozna,
 * a valódi kijelzőmérethez hasonlítunk: osztott képernyőn az ablak a kijelző
 * teljes szélességét vagy magasságát kitölti, lebegő ablakban egyiket sem.
 */
fun Activity.isFloatingWindow(): Boolean {
    if (!isInMultiWindowMode) return false
    val cfg = resources.configuration.toString()
    if (cfg.contains("mWindowingMode=freeform")) return true
    if (cfg.contains("mWindowingMode=multi-window") || cfg.contains("mWindowingMode=split-screen")) return false
    val bounds = windowManager.currentWindowMetrics.bounds
    val real = DisplayMetrics()
    @Suppress("DEPRECATION")
    display?.getRealMetrics(real)
    if (real.widthPixels <= 0 || real.heightPixels <= 0) return true
    return bounds.width() < real.widthPixels && bounds.height() < real.heightPixels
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
