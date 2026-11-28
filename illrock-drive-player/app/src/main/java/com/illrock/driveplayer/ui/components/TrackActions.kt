package com.illrock.driveplayer.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import com.illrock.driveplayer.data.TrackRef

/**
 * App-wide track actions offered in every track menu (provided once by the shell, so lists
 * don't have to thread these callbacks through every screen).
 */
class TrackActions(
    val favoriteIds: Set<String>,
    val toggleFavorite: (TrackRef) -> Unit,
    /** Opens the "add to playlist" chooser for these tracks. */
    val addToPlaylist: (List<TrackRef>) -> Unit,
)

val LocalTrackActions = staticCompositionLocalOf<TrackActions?> { null }
