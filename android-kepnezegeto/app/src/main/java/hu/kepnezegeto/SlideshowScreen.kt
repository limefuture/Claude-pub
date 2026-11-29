package hu.kepnezegeto

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun SlideshowScreen(state: AppState, request: SlideshowRequest, settings: SlideshowSettings) {
    var images by remember { mutableStateOf<List<File>?>(null) }
    LaunchedEffect(request, settings) {
        images = withContext(Dispatchers.IO) { buildSlideshow(request, settings) }
    }
    KeepScreenOn()

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val list = images
        when {
            list == null -> {
                SystemBarsHidden(hidden = true)
                CircularProgressIndicator(color = Color.White)
            }
            list.isEmpty() -> {
                SystemBarsHidden(hidden = false)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Nincs megjeleníthető kép.", color = Color.White)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { state.pop() }) { Text("Vissza") }
                }
            }
            else -> SlideshowPlayer(state, list, settings)
        }
    }
}

@Composable
private fun SlideshowPlayer(state: AppState, images: List<File>, settings: SlideshowSettings) {
    val context = LocalContext.current
    var index by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var showUi by remember { mutableStateOf(false) }
    val rotations = remember { mutableStateMapOf<Int, Int>() }

    SystemBarsHidden(hidden = !showUi)

    fun goNext() {
        if (index < images.lastIndex) index++
        else if (settings.loop) index = 0
        else {
            finished = true
            paused = true
            showUi = true
        }
    }

    fun goPrev() {
        finished = false
        if (index > 0) index--
        else if (settings.loop) index = images.lastIndex
    }

    // Időzítő: kézi lapozás vagy szünet után újraindul; nagyítás közben is fut.
    LaunchedEffect(index, paused) {
        if (!paused && (images.size > 1 || !settings.loop)) {
            delay(settings.seconds * 1000L)
            goNext()
        }
    }
    // A következő kép előtöltése, hogy a váltás azonnali legyen.
    LaunchedEffect(index) {
        if (images.size > 1) {
            val n = (index + 1) % images.size
            context.imageLoader.enqueue(fullImageRequest(context, images[n]))
        }
    }

    val swipeThreshold = with(LocalDensity.current) { 80.dp.toPx() }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        if (total < -swipeThreshold) goNext() else if (total > swipeThreshold) goPrev()
                    },
                    onHorizontalDrag = { change, amount ->
                        total += amount
                        change.consume()
                    },
                )
            },
    ) {
        Crossfade(targetState = index, animationSpec = tween(durationMillis = 700), label = "dia") { i ->
            ZoomableImage(
                displayMode = state.displayMode,
                file = images[i],
                rotation = rotations[i] ?: 0,
                onTap = { showUi = !showUi },
            )
        }

        if (paused && !showUi) {
            Icon(
                Icons.Filled.Pause,
                contentDescription = "Szünet",
                tint = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).size(28.dp),
            )
        }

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
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { state.pop() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kilépés", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        images[index].name,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "${index + 1} / ${images.size}",
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                IconButton(onClick = {
                    val mode = state.cycleDisplayMode()
                    Toast.makeText(context, mode.label, Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Filled.AspectRatio, "Képarány: " + state.displayMode.label, tint = Color.White) }
                IconButton(onClick = { rotations[index] = (rotations[index] ?: 0) - 90 }) {
                    Icon(Icons.Filled.RotateLeft, "Forgatás balra", tint = Color.White)
                }
                IconButton(onClick = { rotations[index] = (rotations[index] ?: 0) + 90 }) {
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
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(OverlayBottom)
                    .navigationBarsPadding()
                    .padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val info = buildString {
                    if (finished) append("A diavetítés véget ért • ")
                    append("${settings.seconds} mp")
                    if (settings.random) append(" • véletlen sorrend")
                    if (settings.loop) append(" • ismétlés")
                }
                Text(info, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OrientationToggleButton(tint = Color.White)
                    IconButton(onClick = { goPrev() }) {
                        Icon(Icons.Filled.SkipPrevious, "Előző", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    IconButton(
                        onClick = {
                            if (finished) {
                                finished = false
                                index = 0
                                paused = false
                            } else {
                                paused = !paused
                            }
                        },
                        modifier = Modifier.size(64.dp),
                    ) {
                        Icon(
                            if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            if (paused) "Lejátszás" else "Szünet",
                            tint = Color.White,
                            modifier = Modifier.size(48.dp),
                        )
                    }
                    IconButton(onClick = { goNext() }) {
                        Icon(Icons.Filled.SkipNext, "Következő", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }
            }
        }
    }
}
