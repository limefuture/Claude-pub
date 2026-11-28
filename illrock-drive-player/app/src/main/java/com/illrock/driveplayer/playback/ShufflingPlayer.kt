package com.illrock.driveplayer.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder

/**
 * Shuffle by physically reordering the playlist instead of ExoPlayer's hidden shuffle order.
 * Benefits: the queue on screen is always the real play order, and "play next" works while
 * shuffled. ExoPlayer itself runs with an identity shuffle order, so its shuffle flag is just a
 * state bit that still fires the normal events (notification, controllers).
 */
@OptIn(UnstableApi::class)
class ShufflingPlayer(private val exo: ExoPlayer) : ForwardingPlayer(exo) {
    /** mediaIds in the original (unshuffled) order, while shuffled. Persisted with the queue. */
    var originalOrder: List<String>? = null

    init {
        exo.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(exo.mediaItemCount))
    }

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (shuffleModeEnabled == exo.shuffleModeEnabled) return
        if (shuffleModeEnabled) shuffleAroundCurrent() else restoreOriginalOrder()
        super.setShuffleModeEnabled(shuffleModeEnabled)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>) =
        setMediaItems(mediaItems, 0, C.TIME_UNSET)

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) =
        setMediaItems(mediaItems, 0, if (resetPosition) C.TIME_UNSET else exo.currentPosition)

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
        if (!exo.shuffleModeEnabled || mediaItems.size < 2) {
            originalOrder = null
            super.setMediaItems(mediaItems, startIndex, startPositionMs)
            return
        }
        originalOrder = mediaItems.map { it.mediaId }
        val start = if (startIndex in mediaItems.indices) startIndex else mediaItems.indices.random()
        val first = mediaItems[start]
        val rest = mediaItems.filterIndexed { i, _ -> i != start }.shuffled()
        super.setMediaItems(listOf(first) + rest, 0, startPositionMs)
    }

    private fun currentItems(): List<MediaItem> = (0 until exo.mediaItemCount).map { exo.getMediaItemAt(it) }

    private fun shuffleAroundCurrent() {
        val items = currentItems()
        originalOrder = items.map { it.mediaId }
        if (items.size < 2) return
        val cur = exo.currentMediaItemIndex.coerceIn(items.indices)
        val others = items.filterIndexed { i, _ -> i != cur }.shuffled()
        keepOnlyCurrent(cur, items.size)
        exo.addMediaItems(1, others)
    }

    private fun restoreOriginalOrder() {
        val orig = originalOrder ?: return
        originalOrder = null
        val items = currentItems()
        if (items.size < 2) return
        val cur = exo.currentMediaItemIndex.coerceIn(items.indices)
        val curId = items[cur].mediaId
        val byId = items.associateBy { it.mediaId }
        val origSet = orig.toHashSet()
        // Original order for surviving items, then anything added while shuffled.
        val ordered = orig.mapNotNull { byId[it] } + items.filter { it.mediaId !in origSet }
        val newCur = ordered.indexOfFirst { it.mediaId == curId }
        keepOnlyCurrent(cur, items.size)
        exo.addMediaItems(0, ordered.subList(0, newCur))
        exo.addMediaItems(ordered.subList(newCur + 1, ordered.size))
    }

    /** Removes everything except the playing item, so playback is never interrupted. */
    private fun keepOnlyCurrent(cur: Int, size: Int) {
        if (cur + 1 < size) exo.removeMediaItems(cur + 1, size)
        if (cur > 0) exo.removeMediaItems(0, cur)
    }
}
