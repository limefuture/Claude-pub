package hu.kepnezegeto

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.util.DisplayMetrics
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ScreenLockRotation
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Ablakállapot (a MainActivity frissíti). */
object WindowMode {
    var inMultiWindow by mutableStateOf(false)

    /** Az app maga rögzítette-e a tájolást (álló vagy fekvő). */
    var orientationLocked by mutableStateOf(false)
}

/**
 * Biztosan osztott képernyő-e. Csak ilyenkor rejtjük el a tájolás gombot és
 * oldjuk fel a rögzítést, mert ott a csúszka dönt az ablak méretéről.
 *
 * Osztott képernyőn az ablak a kijelző teljes szélességét vagy magasságát
 * kitölti; lebegő ablakban egyiket sem. A "freeform" ablakmód mindig lebegő.
 */
fun Activity.isSplitScreen(): Boolean {
    if (!isInMultiWindowMode) return false
    val cfg = resources.configuration.toString()
    if (cfg.contains("mWindowingMode=freeform")) return false
    val bounds = windowManager.currentWindowMetrics.bounds
    val real = DisplayMetrics()
    @Suppress("DEPRECATION")
    display?.getRealMetrics(real)
    if (real.widthPixels <= 0 || real.heightPixels <= 0) {
        return cfg.contains("mWindowingMode=multi-window") || cfg.contains("mWindowingMode=split-screen")
    }
    val tolerance = 4
    return bounds.width() >= real.widthPixels - tolerance || bounds.height() >= real.heightPixels - tolerance
}

fun Activity.setOrientationLock(orientation: Int) {
    requestedOrientation = orientation
    WindowMode.orientationLocked = orientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}

/**
 * Álló / fekvő váltás, mint a VLC lakat gombja. Teljes képernyőn és lebegő
 * ablakban is látszik; osztott képernyőn nem.
 * Koppintás: átvált a másik tájolásra és rögzíti. Hosszú nyomás: automatikus.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OrientationToggleButton(tint: Color = LocalContentColor.current) {
    val context = LocalContext.current
    val activity = context.findActivity() ?: return
    val configuration = LocalConfiguration.current
    // A WindowMode.inMultiWindow olvasása miatt ablakmód-váltáskor is frissül.
    // Ha mi rögzítettük a tájolást, mindig látszik, hogy vissza lehessen váltani.
    if (!WindowMode.orientationLocked && WindowMode.inMultiWindow && activity.isSplitScreen()) return
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val locked = WindowMode.orientationLocked
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .combinedClickable(
                onClickLabel = if (landscape) "Álló ablak" else "Fekvő ablak",
                onClick = {
                    activity.setOrientationLock(
                        if (landscape) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                    )
                },
                onLongClickLabel = "Automatikus forgatás",
                onLongClick = {
                    activity.setOrientationLock(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
                    Toast.makeText(context, "Automatikus forgatás", Toast.LENGTH_SHORT).show()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (locked) Icons.Filled.ScreenLockRotation else Icons.Filled.ScreenRotation,
            contentDescription = if (landscape) "Álló ablak" else "Fekvő ablak",
            tint = tint,
        )
    }
}
