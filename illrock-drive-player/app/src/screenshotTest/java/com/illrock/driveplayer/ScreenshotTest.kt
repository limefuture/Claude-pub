package com.illrock.driveplayer

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.illrock.driveplayer.data.FavoriteFolder
import com.illrock.driveplayer.playback.PlaybackUi
import com.illrock.driveplayer.playback.PlayerConnection
import com.illrock.driveplayer.ui.library.LibraryHomeScreen
import com.illrock.driveplayer.ui.player.PlayerScreen
import com.illrock.driveplayer.ui.shell.BottomDock
import com.illrock.driveplayer.ui.shell.Tab
import com.illrock.driveplayer.ui.theme.IllrockTheme
import com.illrock.driveplayer.ui.theme.MistBackground
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders key screens to PNGs under app/build/outputs/roborazzi for visual review. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val cover = javaClass.classLoader!!.getResourceAsStream("sample_cover.jpg").readBytes()
    private val sample = PlaybackUi(
        hasMedia = true, mediaId = "x#1", fileId = "x", title = "Back The Funk", subtitle = "Becking - Back The Funk",
        artwork = cover, isPlaying = false, positionMs = 65_000, durationMs = 159_000, shuffle = true,
        repeatMode = Player.REPEAT_MODE_ONE, index = 1, count = 51, formatInfo = "44.1 kHz  320 kbps  MP3",
    )

    @Test
    fun player() {
        val conn = PlayerConnection(ApplicationProvider.getApplicationContext())
        compose.setContent { IllrockTheme { PlayerScreen(sample, conn, onClose = {}, onSelectTab = {}) } }
        compose.waitForIdle()
        Thread.sleep(500) // let the cover decode + palette run
        compose.mainClock.advanceTimeBy(1000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/player.png")
    }

    @Test
    fun home() {
        val favs = listOf(FavoriteFolder("1", "ZENÉK", "Saját meghajtó"), FavoriteFolder("2", "illrock beatek", "ZENÉK"))
        compose.setContent {
            IllrockTheme {
                MistBackground {
                    Box(Modifier.fillMaxSize()) {
                        LibraryHomeScreen(
                            email = "teszt@example.com", favorites = favs,
                            scan = com.illrock.driveplayer.library.ScanStatus(trackCount = 1234, lastScanAt = 1L),
                            onRefreshLibrary = {}, onCancelScan = {}, contentPadding = PaddingValues(bottom = 160.dp),
                            onOpen = {}, onOpenFavorite = {}, onPlayFavorite = { _, _ -> }, onRemoveFavorite = {}, onSignOut = {},
                        )
                        BottomDock(sample, Tab.Library, {}, {}, {}, {}, {}, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home.png")
    }
}
