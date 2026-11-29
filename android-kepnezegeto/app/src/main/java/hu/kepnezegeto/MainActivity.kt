package hu.kepnezegeto

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lastNightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        WindowMode.inMultiWindow = isInMultiWindowMode
        releaseOrientationInSplitScreen()
        val app = application as App
        setContent {
            AppTheme {
                AppRoot(app.playlists)
            }
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        WindowMode.inMultiWindow = isInMultiWindowMode
        releaseOrientationInSplitScreen()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        WindowMode.inMultiWindow = isInMultiWindowMode
        // Itt nem oldjuk fel a tájolást: egy fekvő lebegő ablak is lehet olyan
        // széles, mint a kijelző. Csak ablakmód-váltáskor (lásd fent).
        // Csak világos/sötét váltáskor állítjuk újra a rendszersávokat, nem
        // minden átméretezéskor (osztott képernyőn a csúszka húzása is az).
        val night = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (night != lastNightMode) {
            lastNightMode = night
            enableEdgeToEdge()
        }
    }

    private var lastNightMode = Configuration.UI_MODE_NIGHT_UNDEFINED

    /**
     * Osztott képernyőn nem tartunk rögzített tájolást, mert ott a csúszka
     * dönt (különben visszaugrik a felére). Teljes képernyőn és lebegő
     * ablakban a felhasználó választása marad.
     */
    private fun releaseOrientationInSplitScreen() {
        if (isSplitScreen() && requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
            setOrientationLock(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        }
    }
}

@Composable
fun AppRoot(store: PlaylistStore) {
    var hasAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasAccess = Environment.isExternalStorageManager()
    }
    if (hasAccess) MainContent(store) else PermissionScreen()
}

@Composable
private fun MainContent(store: PlaylistStore) {
    val context = LocalContext.current
    val state = remember { AppState(context.applicationContext, store) }
    val holder = rememberSaveableStateHolder()
    state.onEntryRemoved = { id -> holder.removeState(id) }

    BackHandler(enabled = state.backStack.size > 1) { state.pop() }

    val entry = state.backStack.last()
    key(entry.id) {
        holder.SaveableStateProvider(entry.id) {
            when (val screen = entry.screen) {
                Screen.Browser -> BrowserScreen(state)
                is Screen.Viewer -> ViewerScreen(state, screen.images, screen.start)
                is Screen.Slideshow -> SlideshowScreen(state, screen.request, screen.settings)
                Screen.Playlists -> PlaylistsScreen(state)
                is Screen.PlaylistDetail -> PlaylistDetailScreen(state, screen.id)
            }
        }
    }

    state.slideshowRequest?.let { req ->
        SlideshowSetupDialog(
            request = req,
            initial = remember(req) { state.prefs.loadSettings() },
            onDismiss = { state.slideshowRequest = null },
            onStart = { settings ->
                state.prefs.saveSettings(settings)
                state.slideshowRequest = null
                state.push(Screen.Slideshow(req, settings))
            },
        )
    }
    state.addRequest?.let { items ->
        AddToPlaylistDialog(store, items, onDismiss = { state.addRequest = null })
    }
}
