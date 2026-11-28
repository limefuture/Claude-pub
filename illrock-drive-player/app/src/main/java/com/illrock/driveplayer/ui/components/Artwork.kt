package com.illrock.driveplayer.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import com.illrock.driveplayer.ui.theme.IllrockColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DecodedArt(val image: ImageBitmap, val tint: Color?)

/** Decodes embedded cover bytes off the main thread and derives a tint colour with Palette. */
@Composable
fun rememberArtwork(bytes: ByteArray?, path: String? = null, maxSize: Int = 1024): DecodedArt? {
    val art by produceState<DecodedArt?>(initialValue = null, bytes, path) {
        value = withContext(Dispatchers.Default) {
            when {
                bytes != null -> decode(bytes, maxSize)
                path != null -> runCatching { java.io.File(path).readBytes() }.getOrNull()?.let { decode(it, maxSize) }
                else -> null
            }
        }
    }
    return art
}

private fun decode(bytes: ByteArray, maxSize: Int): DecodedArt? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxSize && bounds.outHeight / (sample * 2) >= maxSize) sample *= 2
    val bmp: Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return null
    val palette = Palette.from(bmp).maximumColorCount(16).generate()
    val swatch = palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch
    DecodedArt(bmp.asImageBitmap(), swatch?.rgb?.let { Color(it) })
}.getOrNull()

/** Square cover tile with a quiet placeholder when there is no art. */
@Composable
fun CoverTile(
    art: ImageBitmap?,
    modifier: Modifier = Modifier,
    corner: Dp = 8.dp,
    placeholder: ImageVector = Icons.Rounded.MusicNote,
) {
    Box(
        modifier.clip(RoundedCornerShape(corner)).background(Color(0xFFDADADF)),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) {
            Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(placeholder, null, Modifier.fillMaxWidth(0.42f), tint = IllrockColors.TextDim.copy(alpha = 0.6f))
        }
    }
}

@Composable
fun FolderTile(modifier: Modifier = Modifier) = CoverTile(null, modifier, placeholder = Icons.Rounded.Folder)

/** Cover from a cached file path (Coil, memory-cached), with the same placeholder style. */
@Composable
fun CoverImage(
    path: String?,
    modifier: Modifier = Modifier,
    corner: Dp = 8.dp,
    placeholder: ImageVector = Icons.Rounded.MusicNote,
) {
    Box(
        modifier.clip(RoundedCornerShape(corner)).background(Color(0xFFDADADF)),
        contentAlignment = Alignment.Center,
    ) {
        if (path != null) {
            coil3.compose.AsyncImage(
                model = java.io.File(path),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(placeholder, null, Modifier.fillMaxWidth(0.42f), tint = IllrockColors.TextDim.copy(alpha = 0.6f))
        }
    }
}
