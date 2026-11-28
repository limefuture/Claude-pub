package com.illrock.driveplayer.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import com.illrock.driveplayer.ui.components.LocalTrackActions
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.illrock.driveplayer.playback.PlaybackUi
import com.illrock.driveplayer.playback.PlayerConnection
import com.illrock.driveplayer.ui.components.CoverTile
import com.illrock.driveplayer.ui.components.formatTime
import com.illrock.driveplayer.ui.components.rememberArtwork
import com.illrock.driveplayer.ui.shell.DockTabs
import com.illrock.driveplayer.ui.shell.Tab
import com.illrock.driveplayer.ui.theme.IllrockColors
import com.illrock.driveplayer.ui.theme.MistBackground
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun PlayerScreen(
    s: PlaybackUi,
    player: PlayerConnection,
    onClose: () -> Unit,
    onSelectTab: (Tab) -> Unit,
) {
    BackHandler(onBack = onClose)
    val art = rememberArtwork(s.artwork, s.artworkPath)
    val tint by animateColorAsState(art?.tint ?: IllrockColors.BackgroundTop, tween(700), label = "tint")
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    MistBackground(tint = tint) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Column(
                Modifier.weight(1f).padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Bezárás", Modifier.size(30.dp), tint = IllrockColors.Ink.copy(alpha = 0.55f))
                    }
                }
                Spacer(Modifier.height(4.dp))

                CoverPager(s, art?.image, player)

                Spacer(Modifier.height(36.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            s.title, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        if (s.subtitle.isNotBlank()) {
                            Text(
                                s.subtitle, color = IllrockColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    val actions = LocalTrackActions.current
                    val isFav = actions != null && s.fileId != null && s.fileId in actions.favoriteIds
                    if (actions != null) {
                        IconButton(onClick = { player.currentRef()?.let(actions.toggleFavorite) }) {
                            Icon(
                                if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                if (isFav) "Eltávolítás a kedvencekből" else "Kedvencekhez",
                                tint = if (isFav) IllrockColors.Accent else IllrockColors.InkSoft,
                            )
                        }
                    }
                    Box {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).border(1.dp, IllrockColors.Line, CircleShape)
                                .clickable { menuOpen = true },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.MoreVert, "Menü", Modifier.size(20.dp)) }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Várólista") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                                onClick = { menuOpen = false; onSelectTab(Tab.Queue) },
                            )
                            actions?.let { a ->
                                DropdownMenuItem(
                                    text = { Text("Hozzáadás listához…") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                                    onClick = { menuOpen = false; player.currentRef()?.let { a.addToPlaylist(listOf(it)) } },
                                )
                            }
                            DropdownMenuItem(text = { Text("Várólista törlése") }, onClick = {
                                menuOpen = false; player.clearQueue(); onClose()
                            })
                        }
                    }
                }

                Spacer(Modifier.height(30.dp))
                val progress = if (s.durationMs > 0) s.positionMs.toFloat() / s.durationMs else 0f
                WaveSeekBar(
                    seed = s.fileId,
                    progress = progress.coerceIn(0f, 1f),
                    onScrub = { scrubFraction = it },
                    onSeek = { f -> if (s.durationMs > 0) player.seekTo((f * s.durationMs).toLong()) },
                )
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val shownPos = scrubFraction?.let { (it * s.durationMs).toLong() } ?: s.positionMs
                    Text(formatTime(shownPos), style = MaterialTheme.typography.labelMedium, color = IllrockColors.InkSoft)
                    Spacer(Modifier.weight(1f))
                    Text(formatTime(s.durationMs), style = MaterialTheme.typography.labelMedium, color = IllrockColors.InkSoft)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ModeButton(
                        icon = if (s.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        active = s.repeatMode != Player.REPEAT_MODE_OFF,
                        label = when (s.repeatMode) {
                            Player.REPEAT_MODE_ONE -> "Ismétlés: egy szám"
                            Player.REPEAT_MODE_ALL -> "Ismétlés: teljes lista"
                            else -> "Ismétlés: ki"
                        },
                        onClick = player::cycleRepeat,
                    )
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FormatChip(s.formatInfo)
                        if (s.count > 0) {
                            Text(
                                "${s.index + 1} / ${s.count}", style = MaterialTheme.typography.labelSmall,
                                color = IllrockColors.InkSoft, modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    ModeButton(
                        icon = Icons.Rounded.Shuffle,
                        active = s.shuffle,
                        label = if (s.shuffle) "Véletlen sorrend: be" else "Véletlen sorrend: ki",
                        onClick = player::toggleShuffle,
                    )
                }

                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = player::previous, Modifier.size(72.dp)) {
                        Icon(Icons.Rounded.FastRewind, "Előző", Modifier.size(44.dp), tint = ControlInk)
                    }
                    Box(
                        Modifier.size(96.dp).clip(CircleShape).clickable(onClick = player::togglePlayPause),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (s.isBuffering) CircularProgressIndicator(Modifier.size(84.dp), color = IllrockColors.Accent, strokeWidth = 2.dp)
                        Icon(
                            if (s.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (s.isPlaying) "Szünet" else "Lejátszás",
                            tint = ControlInk, modifier = Modifier.size(76.dp),
                        )
                    }
                    IconButton(onClick = player::next, Modifier.size(72.dp)) {
                        Icon(Icons.Rounded.FastForward, "Következő", Modifier.size(44.dp), tint = ControlInk)
                    }
                }
                if (s.error != null) {
                    Text(
                        s.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Spacer(Modifier.weight(0.6f))
            }
            DockTabs(selected = null, onSelect = onSelectTab, modifier = Modifier.padding(bottom = 8.dp))
        }
    }
}

private val ControlInk = IllrockColors.Ink.copy(alpha = 0.62f)

/** Swipe the cover left/right to change track. */
@Composable
private fun CoverPager(s: PlaybackUi, art: androidx.compose.ui.graphics.ImageBitmap?, player: PlayerConnection) {
    val count = s.count.coerceAtLeast(1)
    val pager = rememberPagerState(initialPage = s.index.coerceIn(0, count - 1)) { count }

    // Follow external track changes.
    LaunchedEffect(s.index, s.count) {
        if (s.index in 0 until count && pager.currentPage != s.index) pager.animateScrollToPage(s.index)
    }
    // User swiped to another page → play that track.
    val latest by rememberUpdatedState(s)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
            if (page != latest.index && page in 0 until latest.count) player.skipTo(page)
        }
    }

    // Cap the cover at ~44% of the screen height so controls always fit on shorter phones.
    val maxCover = (LocalConfiguration.current.screenHeightDp * 0.44f).dp
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 0.dp),
        pageSpacing = 24.dp,
        modifier = Modifier.fillMaxWidth().heightIn(max = maxCover),
        key = { it },
    ) { page ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        CoverTile(
            art = if (page == s.index) art else null,
            modifier = Modifier
                .widthIn(max = maxCover)
                .fillMaxWidth()
                .aspectRatio(1f)
                .shadow(28.dp, RoundedCornerShape(12.dp), ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.45f)),
            corner = 12.dp,
        )
        }
    }
}

@Composable
private fun ModeButton(icon: androidx.compose.ui.graphics.vector.ImageVector, active: Boolean, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (active) IllrockColors.Accent else IllrockColors.InkSoft.copy(alpha = 0.55f))
            if (active) {
                Box(
                    Modifier.padding(top = 30.dp).size(4.dp).clip(CircleShape).background(IllrockColors.Accent)
                )
            }
        }
    }
}

@Composable
private fun FormatChip(info: String?) {
    if (info == null) return
    Box(
        Modifier.clip(RoundedCornerShape(50)).border(1.dp, IllrockColors.Line, RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.35f)).padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Text(info, style = MaterialTheme.typography.labelSmall, color = IllrockColors.InkSoft)
    }
}
