package hu.kepnezegeto

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Nagyítás állapota. A scale 1 = "befér" nézet (a kép egyik oldala a teljes
 * kijelzőt kitölti, a másik irányban fekete sáv lehet).
 */
class ZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    private var contentW = 0f
    private var contentH = 0f
    private var containerW = 0f
    private var containerH = 0f

    /** Ekkora nagyítás tölti ki a kijelzőt fekete sáv nélkül. */
    var fillScale = 2f
        private set

    /** A második dupla koppintás nagyítása (a kitöltött nézet 2,5-szöröse). */
    val deepScale: Float get() = fillScale * 2.5f
    val maxScale: Float get() = max(deepScale * 2f, 10f)

    val isZoomed: Boolean get() = scale > 1.01f

    /** Dupla koppintás után lenyomva tartott ujjal nagyítás folyik (ilyenkor nincs húzás). */
    var quickZooming = false

    fun update(contentW: Float, contentH: Float, containerW: Float, containerH: Float) {
        this.contentW = contentW
        this.contentH = contentH
        this.containerW = containerW
        this.containerH = containerH
        val fill = if (contentW > 0f && contentH > 0f) max(containerW / contentW, containerH / contentH) else 1f
        // Ha a kép aránya egyezik a kijelzőével, a "kitöltés" nem változtatna:
        // ilyenkor az első lépés kétszeres nagyítás.
        fillScale = if (fill < 1.05f) 2f else fill
    }

    private fun clamp(o: Offset, s: Float): Offset {
        val mx = max(0f, (contentW * s - containerW) / 2f)
        val my = max(0f, (contentH * s - containerH) / 2f)
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    /** Csípés és húzás. [centroid] a tároló közepéhez viszonyítva. */
    fun onGesture(centroid: Offset, pan: Offset, zoomChange: Float) {
        val newScale = (scale * zoomChange).coerceIn(1f, maxScale)
        val q = (centroid - offset) / scale
        offset = clamp(centroid - q * newScale + pan, newScale)
        scale = newScale
    }

    /**
     * Dupla koppintás három lépésben:
     * befér → kitölti a képernyőt → belenagyít a koppintás helyére → vissza a befér nézetre.
     */
    suspend fun onDoubleTap(tap: Offset) {
        val targetScale: Float
        val targetOffset: Offset
        when {
            scale <= 1.01f -> {
                targetScale = fillScale
                targetOffset = clamp(Offset.Zero, fillScale)
            }
            scale < deepScale - 0.01f -> {
                val q = (tap - offset) / scale
                targetScale = deepScale
                targetOffset = clamp(tap - q * deepScale, deepScale)
            }
            else -> {
                targetScale = 1f
                targetOffset = Offset.Zero
            }
        }
        val s0 = scale
        val o0 = offset
        animate(0f, 1f, animationSpec = tween(durationMillis = 300)) { v, _ ->
            scale = s0 + (targetScale - s0) * v
            offset = Offset(o0.x + (targetOffset.x - o0.x) * v, o0.y + (targetOffset.y - o0.y) * v)
        }
    }
}

/**
 * Nagyítható, forgatható kép. A forgatás csak a megjelenítést érinti,
 * az eredeti fájl nem változik.
 */
@Composable
fun ZoomableImage(
    file: File,
    rotation: Int,
    modifier: Modifier = Modifier,
    displayMode: DisplayMode = DisplayMode.FIT,
    onTap: () -> Unit = {},
    onZoomChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val request = remember(file) { fullImageRequest(context, file) }
    val painter = rememberAsyncImagePainter(model = request)
    val painterState = painter.state
    val zoom = remember(file) { ZoomState() }
    val scope = rememberCoroutineScope()
    var container by remember { mutableStateOf(IntSize.Zero) }
    val norm = ((rotation % 360) + 360) % 360

    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnZoom by rememberUpdatedState(onZoomChanged)

    LaunchedEffect(norm, displayMode) { zoom.reset() }
    LaunchedEffect(zoom) {
        snapshotFlow { zoom.isZoomed }.distinctUntilChanged().collect { currentOnZoom(it) }
    }

    Box(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { container = it }
            .pointerInput(zoom) {
                // Koppintás, dupla koppintás, valamint "koppints, majd a második
                // koppintásnál tartsd lenyomva és húzd": lefelé húzva nagyít,
                // felfelé kicsinyít, a második koppintás helye körül.
                val zoomDragPx = 120.dp.toPx()
                awaitEachGesture {
                    awaitFirstDown()
                    val firstUp = waitForUpOrCancellation() ?: return@awaitEachGesture
                    val secondDown = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
                        awaitFirstDown()
                    }
                    if (secondDown == null) {
                        currentOnTap()
                        return@awaitEachGesture
                    }
                    if ((secondDown.position - firstUp.position).getDistance() > viewConfiguration.touchSlop * 4) {
                        // Túl messze volt a második koppintás: két külön koppintás.
                        currentOnTap()
                        return@awaitEachGesture
                    }
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val anchor = secondDown.position - center
                    zoom.quickZooming = true
                    try {
                        var dragging = false
                        var lastY = secondDown.position.y
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == secondDown.id } ?: break
                            if (event.changes.count { it.pressed } > 1) break // csípés veszi át
                            if (!change.pressed) {
                                if (!dragging) scope.launch { zoom.onDoubleTap(anchor) }
                                break
                            }
                            val totalDy = change.position.y - secondDown.position.y
                            if (!dragging && abs(totalDy) > viewConfiguration.touchSlop) {
                                dragging = true
                                lastY = change.position.y
                            }
                            if (dragging) {
                                val dy = change.position.y - lastY
                                lastY = change.position.y
                                zoom.onGesture(anchor, Offset.Zero, exp(dy / zoomDragPx))
                                change.consume()
                            }
                        }
                    } finally {
                        zoom.quickZooming = false
                    }
                }
            }
            .pointerInput(zoom) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        // Egy ujjal, nagyítás nélkül a lapozásé a mozdulat.
                        if (!zoom.quickZooming && (pressed >= 2 || zoom.isZoomed)) {
                            val zoomChange = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (centroid.isSpecified && (zoomChange != 1f || pan != Offset.Zero)) {
                                val center = Offset(size.width / 2f, size.height / 2f)
                                zoom.onGesture(centroid - center, pan, zoomChange)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val intrinsic = painter.intrinsicSize
        val ready = painterState is AsyncImagePainter.State.Success &&
            intrinsic.width.isFinite() && intrinsic.height.isFinite() &&
            intrinsic.width > 0f && intrinsic.height > 0f &&
            container.width > 0 && container.height > 0

        if (ready) {
            val swapped = norm == 90 || norm == 270
            val iw = intrinsic.width
            val ih = intrinsic.height
            val rotW = if (swapped) ih else iw
            val rotH = if (swapped) iw else ih
            val cw = container.width.toFloat()
            val ch = container.height.toFloat()
            // A kép doboza forgatás előtt (boxW × boxH) és a forgatott kép
            // képernyőn látható mérete (shownW × shownH) a választott mód szerint.
            val boxW: Float
            val boxH: Float
            when (displayMode) {
                DisplayMode.STRETCH -> {
                    boxW = if (swapped) ch else cw
                    boxH = if (swapped) cw else ch
                }
                else -> {
                    val base = if (displayMode == DisplayMode.FILL) max(cw / rotW, ch / rotH)
                    else min(cw / rotW, ch / rotH)
                    boxW = iw * base
                    boxH = ih * base
                }
            }
            val shownW = if (swapped) boxH else boxW
            val shownH = if (swapped) boxW else boxH
            SideEffect { zoom.update(shownW, shownH, cw, ch) }
            val w = with(density) { boxW.toDp() }
            val h = with(density) { boxH.toDp() }
            Image(
                painter = painter,
                contentDescription = file.name,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .requiredSize(w, h)
                    .graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.offset.x
                        translationY = zoom.offset.y
                        rotationZ = norm.toFloat()
                    },
            )
        } else if (painterState is AsyncImagePainter.State.Error) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Filled.BrokenImage, null, tint = Color.Gray, modifier = Modifier.size(64.dp))
                Text("Nem sikerült megnyitni:\n${file.name}", color = Color.Gray)
            }
        } else {
            // Betöltés közben is ki kell rajzolni, hogy a betöltés elinduljon.
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
