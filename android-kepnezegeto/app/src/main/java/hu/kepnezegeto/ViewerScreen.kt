package hu.kepnezegeto

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File

val OverlayTop = Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))
val OverlayBottom = Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))

@Composable
fun ViewerScreen(state: AppState, images: List<File>, start: Int) {
    if (images.isEmpty()) {
        LaunchedEffect(Unit) { state.pop() }
        return
    }
    val pagerState = rememberPagerState(initialPage = start.coerceIn(0, images.lastIndex)) { images.size }
    // Forgatás képenként, csak a megjelenítésre (a fájl nem változik).
    val rotations = remember { mutableStateMapOf<Int, Int>() }
    var zoomed by remember { mutableStateOf(false) }
    var showUi by rememberSaveable { mutableStateOf(true) }
    val context = LocalContext.current
    LaunchedEffect(pagerState.currentPage) { zoomed = false }

    SystemBarsHidden(hidden = !showUi)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !zoomed,
            beyondViewportPageCount = 1,
            key = { images[it].absolutePath },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            ZoomableImage(
                displayMode = state.displayMode,
                file = images[page],
                rotation = rotations[page] ?: 0,
                onTap = { showUi = !showUi },
                onZoomChanged = { z -> if (page == pagerState.currentPage) zoomed = z },
            )
        }

        val current = pagerState.currentPage
        val file = images[current]

        AnimatedVisibility(
            visible = showUi,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(OverlayTop)
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { state.pop() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Vissza", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        file.name,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "${current + 1} / ${images.size}",
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                OrientationToggleButton(tint = Color.White)
                IconButton(onClick = {
                    val mode = state.cycleDisplayMode()
                    Toast.makeText(context, mode.label, Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Filled.AspectRatio, "Képarány: " + state.displayMode.label, tint = Color.White) }
                IconButton(onClick = { rotations[current] = (rotations[current] ?: 0) - 90 }) {
                    Icon(Icons.Filled.RotateLeft, "Forgatás balra", tint = Color.White)
                }
                IconButton(onClick = { rotations[current] = (rotations[current] ?: 0) + 90 }) {
                    Icon(Icons.Filled.RotateRight, "Forgatás jobbra", tint = Color.White)
                }
            }
        }

        AnimatedVisibility(
            visible = showUi,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(OverlayBottom)
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Dupla koppintás: kitöltés → nagyítás → vissza",
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    state.addRequest = listOf(PlaylistItem(file.absolutePath, false))
                }) { Icon(Icons.Filled.PlaylistAdd, "Hozzáadás listához", tint = Color.White) }
                IconButton(onClick = {
                    val parentName = file.parentFile?.name ?: "Képek"
                    state.slideshowRequest = SlideshowRequest(
                        title = parentName,
                        sources = images.map { PlaylistItem(it.absolutePath, false) },
                        startFile = file,
                    )
                }) { Icon(Icons.Filled.PlayArrow, "Diavetítés innen", tint = Color.White) }
            }
        }
    }
}
