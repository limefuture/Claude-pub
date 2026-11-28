package com.illrock.driveplayer.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Timeline
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.illrock.driveplayer.IllrockApp
import com.illrock.driveplayer.MainActivity
import com.illrock.driveplayer.R

/**
 * Background playback: owns ExoPlayer + MediaSession. Media3 builds the media notification,
 * lock-screen controls and headset-button handling from the session automatically.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var exo: ExoPlayer
    private lateinit var player: ShufflingPlayer
    private val prefs by lazy { getSharedPreferences("playback", MODE_PRIVATE) }
    private lateinit var queueStore: QueueStore
    private val handler = Handler(Looper.getMainLooper())
    private val saveQueueRunnable = Runnable { queueStore.saveQueue(allItems(), player.originalOrder) }
    private val positionTicker = object : Runnable {
        override fun run() {
            savePosition()
            if (exo.isPlaying) handler.postDelayed(this, 10_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val container = (application as IllrockApp).container
        exo = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(OkHttpDataSource.Factory(container.okHttpClient))
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_NETWORK)  // keep CPU + Wi-Fi alive while streaming with screen off
            .build()
        exo.repeatMode = prefs.getInt(PREF_REPEAT, Player.REPEAT_MODE_OFF)
        exo.shuffleModeEnabled = prefs.getBoolean(PREF_SHUFFLE, false)
        player = ShufflingPlayer(exo)
        queueStore = container.queueStore
        restoreQueue()
        exo.addListener(ServiceListener())

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_stat_illrock)
            }
        )

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setCallback(SessionCallback())
            .setSessionActivity(openApp)
            .setMediaButtonPreferences(buttons())
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away keeps music going; if nothing plays, shut down completely.
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0 || p.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::exo.isInitialized && exo.mediaItemCount > 0) {
            queueStore.saveQueue(allItems(), player.originalOrder)
            savePosition()
        }
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    // --- resume after restart -----------------------------------------------------------------

    /** Puts the last queue back (paused, not yet buffering – nothing is downloaded until play). */
    private fun restoreQueue() {
        val r = queueStore.load() ?: return
        exo.setMediaItems(r.items, r.index, r.positionMs)
        player.originalOrder = if (exo.shuffleModeEnabled) r.originalOrder else null
    }

    private fun allItems(): List<MediaItem> = (0 until exo.mediaItemCount).map { exo.getMediaItemAt(it) }

    private fun savePosition() {
        if (exo.mediaItemCount == 0) return
        queueStore.savePosition(exo.currentMediaItem?.mediaId, exo.currentMediaItemIndex, exo.currentPosition)
    }

    // --- notification / lock screen extra buttons -------------------------------------------

    private fun buttons(): List<CommandButton> {
        val shuffleOn = exo.shuffleModeEnabled
        val repeatIcon = when (exo.repeatMode) {
            Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
            Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
            else -> CommandButton.ICON_REPEAT_OFF
        }
        return listOf(
            CommandButton.Builder(if (shuffleOn) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
                .setDisplayName(if (shuffleOn) "Keverés kikapcsolása" else "Keverés bekapcsolása")
                .setSessionCommand(CMD_SHUFFLE)
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build(),
            CommandButton.Builder(repeatIcon)
                .setDisplayName("Ismétlés módja")
                .setSessionCommand(CMD_REPEAT)
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build(),
        )
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(CMD_SHUFFLE)
                .add(CMD_REPEAT)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(commands)
                .setMediaButtonPreferences(buttons())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_SHUFFLE -> player.shuffleModeEnabled = !player.shuffleModeEnabled
                ACTION_REPEAT -> player.repeatMode = nextRepeatMode(player.repeatMode)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /** Headset "play" / system media resumption when nothing is loaded: resume the saved queue. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val r = queueStore.load()
                ?: return Futures.immediateFailedFuture(UnsupportedOperationException("Nincs mentett várólista"))
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(r.items, r.index, r.positionMs))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { it.withPlayableUri() }.toMutableList())
    }

    // --- player events ------------------------------------------------------------------------

    private inner class ServiceListener : Player.Listener {
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            prefs.edit().putBoolean(PREF_SHUFFLE, shuffleModeEnabled).apply()
            session?.setMediaButtonPreferences(buttons())
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            prefs.edit().putInt(PREF_REPEAT, repeatMode).apply()
            session?.setMediaButtonPreferences(buttons())
        }

        override fun onTracksChanged(tracks: Tracks) = applyEmbeddedTags(tracks)

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            dropOldArtwork()
            savePosition()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // Debounced: tag updates and drag-reorders can fire many changes in a row.
            handler.removeCallbacks(saveQueueRunnable)
            handler.postDelayed(saveQueueRunnable, 1500)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            savePosition()
            handler.removeCallbacks(positionTicker)
            if (isPlaying) handler.postDelayed(positionTicker, 10_000)
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = savePosition()

        override fun onPlayerError(error: PlaybackException) {
            // A broken/unsupported file shouldn't stop the whole queue: skip it.
            val fileProblem = error.errorCode in 3000..4999 // parsing (3xxx) + decoding (4xxx)
            if (fileProblem && exo.hasNextMediaItem()) {
                val name = exo.currentMediaItem?.mediaMetadata?.title ?: "?"
                session?.setSessionExtras(Bundle().apply {
                    putString(EXTRA_NOTICE, "Átugorva (nem lejátszható): $name")
                    putLong(EXTRA_NOTICE_TIME, System.currentTimeMillis())
                })
                exo.seekToNextMediaItem()
                exo.prepare()
                exo.play()
            }
        }
    }

    /** Copy ID3 / Vorbis / MP4 tags and embedded cover of the playing file into its MediaItem. */
    private fun applyEmbeddedTags(tracks: Tracks) {
        val index = exo.currentMediaItemIndex
        val item = exo.currentMediaItem ?: return
        val tags = MediaMetadata.Builder()
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) group.getTrackFormat(i).metadata?.let { tags.populateFromMetadata(it) }
        }
        val t = tags.build()
        val old = item.mediaMetadata
        val alreadyTagged = old.extras?.getBoolean(MediaKeys.TAGGED) == true
        val artworkMissing = old.artworkData == null && t.artworkData != null
        if (alreadyTagged && !artworkMissing) return

        val extras = Bundle(old.extras ?: Bundle()).apply { putBoolean(MediaKeys.TAGGED, true) }
        val merged = old.buildUpon().apply {
            t.title?.let { setTitle(it) }
            t.artist?.let { setArtist(it) }
            t.albumTitle?.let { setAlbumTitle(it) }
            t.albumArtist?.let { setAlbumArtist(it) }
            t.trackNumber?.let { setTrackNumber(it) }
            t.recordingYear?.let { setRecordingYear(it) }
            t.genre?.let { setGenre(it) }
            t.artworkData?.let { setArtworkData(it, t.artworkDataType) }
            setExtras(extras)
        }.build()
        exo.replaceMediaItem(index, item.buildUpon().setMediaMetadata(merged).build())
    }

    /** Keep embedded covers only for the current item so long queues don't hog memory. */
    private fun dropOldArtwork() {
        val current = exo.currentMediaItemIndex
        for (i in 0 until exo.mediaItemCount) {
            if (i == current) continue
            val it = exo.getMediaItemAt(i)
            if (it.mediaMetadata.artworkData != null) {
                val stripped = it.mediaMetadata.buildUpon().setArtworkData(null, null).build()
                exo.replaceMediaItem(i, it.buildUpon().setMediaMetadata(stripped).build())
            }
        }
    }

    companion object {
        const val ACTION_SHUFFLE = "illrock.TOGGLE_SHUFFLE"
        const val ACTION_REPEAT = "illrock.CYCLE_REPEAT"
        val CMD_SHUFFLE = SessionCommand(ACTION_SHUFFLE, Bundle.EMPTY)
        val CMD_REPEAT = SessionCommand(ACTION_REPEAT, Bundle.EMPTY)
        const val EXTRA_NOTICE = "notice"
        const val EXTRA_NOTICE_TIME = "noticeTime"
        private const val PREF_SHUFFLE = "shuffle"
        private const val PREF_REPEAT = "repeat"

        /** Off → whole list/folder → one track → off. */
        fun nextRepeatMode(mode: Int) = when (mode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
}
