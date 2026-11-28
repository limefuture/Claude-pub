package hu.kepnezegeto

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import coil.memory.MemoryCache

class App : Application(), ImageLoaderFactory {

    val playlists: PlaylistStore by lazy { PlaylistStore(this) }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            // Az Android saját dekódere: animált GIF/WebP, HEIC/HEIF, AVIF is.
            .components { add(ImageDecoderDecoder.Factory()) }
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
            .crossfade(false)
            .build()
}
