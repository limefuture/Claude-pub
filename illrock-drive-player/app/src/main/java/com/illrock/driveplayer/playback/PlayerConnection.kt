package com.illrock.driveplayer.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.illrock.driveplayer.data.db.TrackEntity
import com.illrock.driveplayer.data.TrackRef
import com.illrock.driveplayer.data.toDriveFile
import com.illrock.driveplayer.data.toRef
import com.illrock.driveplayer.drive.DriveFile
import com.illrock.driveplayer.util.toUserMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackUi(
    val hasMedia: Boolean = false,
    val mediaId: String? = null,
    val fileId: String? = null,
    val title: String = "",
    val subtitle: String = "",
    val artwork: ByteArray? = null,
    /** Cached cover file of library tracks (until the stream's own embedded art arrives). */
    val artworkPath: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val index: Int = 0,
    val count: Int = 0,
    val formatInfo: String? = null,
    val error: String? = null,
)

data class QueueEntry(
    val index: Int,
    val mediaId: String,
    val title: String,
    val subtitle: String,
    val ext: String,
)

/**
 * UI-side handle to [PlaybackService] through a MediaController. Commands issued before the
 * controller is connected are queued and replayed once it is.
 */
class PlayerConnection(
    private val context: Context,
    /** Library lookup so files we already scanned play with full tags + cover. */
    private val known: (String) -> TrackEntity? = { null },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private var ticker: Job? = null
    private var lastNoticeTime = 0L

    private val _state = MutableStateFlow(PlaybackUi())
    val state: StateFlow<PlaybackUi> = _state.asStateFlow()
    private val _queue = MutableStateFlow<List<QueueEntry>>(emptyList())
    val queue: StateFlow<List<QueueEntry>> = _queue.asStateFlow()
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** One-off Hungarian notices for a snackbar. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) = handleExtras(extras)
            })
            .buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: run { future = null; return@addListener }
            controller = c
            c.addListener(listener)
            refreshState()
            refreshQueue()
            pending.toList().forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    fun disconnect() {
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        controller = null
        future = null
        ticker?.cancel()
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else {
            pending += block
            connect()
        }
    }

    // --- commands -----------------------------------------------------------------------------

    /** Replace the queue with [files] and start playing. [shuffle] = play the list shuffled. */
    fun playFiles(files: List<DriveFile>, startIndex: Int = 0, folderName: String? = null, shuffle: Boolean = false) {
        if (files.isEmpty()) return
        val items = files.map { it.toMediaItem(folderName, known(it.id)) }
        withController { c ->
            if (shuffle) {
                c.shuffleModeEnabled = true
                c.setMediaItems(items, items.indices.random(), C.TIME_UNSET)
            } else {
                c.setMediaItems(items, startIndex.coerceIn(items.indices), C.TIME_UNSET)
            }
            c.prepare()
            c.play()
        }
    }

    /** Play library tracks (album, artist, all songs …). */
    fun playTracks(tracks: List<TrackEntity>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        val items = tracks.map { it.toMediaItem() }
        withController { c ->
            if (shuffle) {
                c.shuffleModeEnabled = true
                c.setMediaItems(items, items.indices.random(), C.TIME_UNSET)
            } else c.setMediaItems(items, startIndex.coerceIn(items.indices), C.TIME_UNSET)
            c.prepare()
            c.play()
        }
    }

    /** Playlist / favorites / search items: library tags when known, else the file name. */
    private fun refItem(r: TrackRef): MediaItem = known(r.fileId)?.toMediaItem() ?: r.toDriveFile().toMediaItem(r.folderName)

    fun playRefs(refs: List<TrackRef>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (refs.isEmpty()) return
        val items = refs.map(::refItem)
        withController { c ->
            if (shuffle) {
                c.shuffleModeEnabled = true
                c.setMediaItems(items, items.indices.random(), C.TIME_UNSET)
            } else c.setMediaItems(items, startIndex.coerceIn(items.indices), C.TIME_UNSET)
            c.prepare()
            c.play()
        }
    }

    fun playNextRefs(refs: List<TrackRef>) = insertItems(refs.map(::refItem), next = true)
    fun addRefsToQueue(refs: List<TrackRef>) = insertItems(refs.map(::refItem), next = false)

    /** Current queue as references (for "save queue as playlist"). */
    fun queueRefs(): List<TrackRef> {
        val c = controller ?: return emptyList()
        return (0 until c.mediaItemCount).map { i ->
            val item = c.getMediaItemAt(i)
            val e = item.mediaMetadata.extras
            val fileId = item.fileId
            known(fileId)?.toRef() ?: TrackRef(
                fileId = fileId,
                name = (item.mediaMetadata.title?.toString() ?: fileId) + (e?.getString(MediaKeys.EXT)?.let { ".$it" } ?: ""),
                mimeType = "audio/*",
                size = e?.getLong(MediaKeys.SIZE)?.takeIf { it > 0 },
                folderName = e?.getString(MediaKeys.FOLDER),
                modifiedTime = null, createdTime = null,
            )
        }
    }

    /** The playing track as a reference (for favorite / add-to-playlist on the player screen). */
    fun currentRef(): TrackRef? = controller?.let { c -> queueRefs().getOrNull(c.currentMediaItemIndex) }

    fun playNextTracks(tracks: List<TrackEntity>) = insertItems(tracks.map { it.toMediaItem() }, next = true)
    fun addTracksToQueue(tracks: List<TrackEntity>) = insertItems(tracks.map { it.toMediaItem() }, next = false)

    fun playNext(files: List<DriveFile>, folderName: String?) = insert(files, folderName, next = true)
    fun addToQueue(files: List<DriveFile>, folderName: String?) = insert(files, folderName, next = false)

    private fun insert(files: List<DriveFile>, folderName: String?, next: Boolean) =
        insertItems(files.map { it.toMediaItem(folderName, known(it.id)) }, next)

    private fun insertItems(items: List<MediaItem>, next: Boolean) {
        if (items.isEmpty()) return
        withController { c ->
            val wasEmpty = c.mediaItemCount == 0
            if (next && !wasEmpty) c.addMediaItems(c.currentMediaItemIndex + 1, items) else c.addMediaItems(items)
            if (wasEmpty) { c.prepare(); c.play() }
            _messages.tryEmit(
                when {
                    next -> if (items.size == 1) "Következőként szól" else "${items.size} szám következik"
                    else -> "${items.size} szám a várólista végére került"
                }
            )
        }
    }

    fun togglePlayPause() = withController { c ->
        when {
            c.playbackState == Player.STATE_IDLE -> { c.prepare(); c.play() } // retry after error
            c.playbackState == Player.STATE_ENDED -> { c.seekToDefaultPosition(0); c.play() }
            c.isPlaying -> c.pause()
            else -> c.play()
        }
    }

    fun next() = withController { it.seekToNext() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms) }
    fun skipTo(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) { c.seekToDefaultPosition(index); c.prepare(); c.play() }
    }

    fun toggleShuffle() = withController { c ->
        c.shuffleModeEnabled = !c.shuffleModeEnabled
        _messages.tryEmit(if (c.shuffleModeEnabled) "Véletlen sorrend: BE" else "Véletlen sorrend: KI")
    }

    fun cycleRepeat() = withController { c ->
        c.repeatMode = PlaybackService.nextRepeatMode(c.repeatMode)
        _messages.tryEmit(
            when (c.repeatMode) {
                Player.REPEAT_MODE_ALL -> "Ismétlés: teljes lista / mappa"
                Player.REPEAT_MODE_ONE -> "Ismétlés: egy szám"
                else -> "Ismétlés kikapcsolva"
            }
        )
    }

    fun moveQueueItem(from: Int, to: Int) = withController { c ->
        if (from != to && from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) c.moveMediaItem(from, to)
    }

    fun removeQueueItem(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    /** Move an existing queue entry so it plays right after the current one. */
    fun queueEntryPlayNext(index: Int) = withController { c ->
        val cur = c.currentMediaItemIndex
        if (index == cur) return@withController
        val target = if (index < cur) cur else cur + 1
        c.moveMediaItem(index, target)
        _messages.tryEmit("Következőként szól")
    }

    fun clearQueue() = withController { c -> c.stop(); c.clearMediaItems() }

    fun clearError() = _state.update { it.copy(error = null) }

    // --- state --------------------------------------------------------------------------------

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refreshState()
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) refreshQueue()
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update { it.copy(error = error.toUserMessage()) }
        }
    }

    private fun refreshState() {
        val c = controller ?: return
        val item = c.currentMediaItem
        val meta = c.mediaMetadata
        val duration = c.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        _state.update {
            it.copy(
                hasMedia = item != null,
                mediaId = item?.mediaId,
                fileId = item?.fileId,
                title = meta.title?.toString() ?: item?.mediaMetadata?.title?.toString().orEmpty(),
                subtitle = meta.subtitleLine(),
                artwork = meta.artworkData,
                artworkPath = meta.artworkUri?.path ?: item?.mediaMetadata?.artworkUri?.path,
                isPlaying = c.isPlaying,
                isBuffering = c.playbackState == Player.STATE_BUFFERING,
                positionMs = c.currentPosition.coerceAtLeast(0),
                durationMs = duration,
                shuffle = c.shuffleModeEnabled,
                repeatMode = c.repeatMode,
                index = c.currentMediaItemIndex,
                count = c.mediaItemCount,
                formatInfo = formatInfo(c, item, duration),
                error = if (c.playerError == null) null else it.error,
            )
        }
        if (c.isPlaying) startTicker() else ticker?.cancel()
    }

    private fun refreshQueue() {
        val c = controller ?: return
        _queue.value = (0 until c.mediaItemCount).map { i ->
            val item = c.getMediaItemAt(i)
            val m = item.mediaMetadata
            QueueEntry(
                index = i,
                mediaId = item.mediaId,
                title = m.title?.toString().orEmpty(),
                subtitle = m.subtitleLine(),
                ext = m.extras?.getString(MediaKeys.EXT).orEmpty(),
            )
        }
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                controller?.let { c -> _state.update { it.copy(positionMs = c.currentPosition.coerceAtLeast(0)) } }
                delay(250)
            }
        }
    }

    private fun handleExtras(extras: Bundle) {
        val time = extras.getLong(PlaybackService.EXTRA_NOTICE_TIME)
        val msg = extras.getString(PlaybackService.EXTRA_NOTICE)
        if (msg != null && time > lastNoticeTime) {
            lastNoticeTime = time
            _messages.tryEmit(msg)
        }
    }

    /** e.g. "44.1 kHz · 320 kbps · MP3" */
    private fun formatInfo(c: MediaController, item: MediaItem?, durationMs: Long): String? {
        item ?: return null
        val extras = item.mediaMetadata.extras
        val ext = extras?.getString(MediaKeys.EXT)?.uppercase()
        var sampleRate = Format_NO_VALUE
        var bitrate = Format_NO_VALUE
        for (group in c.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSelected(i)) continue
                val f = group.getTrackFormat(i)
                sampleRate = f.sampleRate
                bitrate = listOf(f.averageBitrate, f.bitrate, f.peakBitrate).firstOrNull { it > 0 } ?: Format_NO_VALUE
            }
        }
        if (bitrate <= 0) {
            val size = extras?.getLong(MediaKeys.SIZE) ?: 0L
            if (size > 0 && durationMs > 0) bitrate = (size * 8_000 / durationMs).toInt()
        }
        val parts = buildList {
            if (sampleRate > 0) add("%.1f kHz".format(sampleRate / 1000f).replace(".0 ", " "))
            if (bitrate > 0) add("${bitrate / 1000} kbps")
            if (!ext.isNullOrBlank()) add(ext)
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("  ")
    }

    private companion object {
        const val Format_NO_VALUE = -1
    }
}
