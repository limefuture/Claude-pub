package com.illrock.driveplayer.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.illrock.driveplayer.drive.DriveFile
import com.illrock.driveplayer.drive.DriveHttp
import com.illrock.driveplayer.util.toUserMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class PlayerUiState(
    val hasMedia: Boolean = false,
    val title: String = "",
    val subtitle: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val error: String? = null,
)

/**
 * Owns the ExoPlayer instance. Audio is streamed straight from Drive
 * (files/{id}?alt=media) through the shared, token-injecting OkHttp client;
 * seeking uses HTTP Range requests which ExoPlayer issues automatically.
 */
@OptIn(UnstableApi::class)
class PlayerManager(context: Context, okHttpClient: OkHttpClient) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(context.applicationContext)
                .setDataSourceFactory(OkHttpDataSource.Factory(okHttpClient))
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
        .build()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()
    private var ticker: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = refresh()
            override fun onPlayerError(error: PlaybackException) {
                _state.update { it.copy(error = error.toUserMessage()) }
            }
        })
    }

    /** Plays [files] starting at [startIndex]; [folderName] is shown as subtitle until tags exist. */
    fun play(files: List<DriveFile>, startIndex: Int = 0, folderName: String? = null) {
        if (files.isEmpty()) return
        player.setMediaItems(files.map { it.toMediaItem(folderName) }, startIndex, 0L)
        player.prepare()
        player.play()
        _state.update { it.copy(error = null) }
    }

    fun togglePlayPause() {
        if (player.playbackState == Player.STATE_IDLE) player.prepare() // retry after an error
        if (player.isPlaying) player.pause() else player.play()
        _state.update { it.copy(error = null) }
    }

    fun next() = player.seekToNextMediaItem()
    fun previous() = player.seekToPrevious()
    fun seekTo(ms: Long) = player.seekTo(ms)
    fun clearError() = _state.update { it.copy(error = null) }

    private fun refresh() {
        val meta = player.mediaMetadata
        _state.update {
            it.copy(
                hasMedia = player.currentMediaItem != null,
                title = meta.title?.toString().orEmpty(),
                subtitle = meta.artist?.toString().orEmpty(),
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceAtLeast(0),
                durationMs = player.duration.takeIf { d -> d != C.TIME_UNSET } ?: 0L,
                hasNext = player.hasNextMediaItem(),
                hasPrevious = player.currentMediaItem != null,
            )
        }
        if (player.isPlaying) startTicker() else ticker?.cancel()
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                _state.update { it.copy(positionMs = player.currentPosition.coerceAtLeast(0)) }
                delay(500)
            }
        }
    }
}

fun DriveFile.toMediaItem(folderName: String?): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setUri(Uri.parse(DriveHttp.mediaUrl(id)))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(name.substringBeforeLast('.'))
            .setArtist(folderName)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build()
    )
    .build()
