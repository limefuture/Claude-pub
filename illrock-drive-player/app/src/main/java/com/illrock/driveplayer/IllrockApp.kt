package com.illrock.driveplayer

import android.app.Application
import com.illrock.driveplayer.auth.AuthManager
import com.illrock.driveplayer.data.FavoriteFolderStore
import com.illrock.driveplayer.data.PlaylistRepository
import com.illrock.driveplayer.playback.QueueStore
import com.illrock.driveplayer.data.db.AppDatabase
import com.illrock.driveplayer.library.CoverStore
import com.illrock.driveplayer.library.LibraryRepository
import com.illrock.driveplayer.library.LibraryScanner
import com.illrock.driveplayer.sort.SortPrefs
import com.illrock.driveplayer.tags.TagReader
import com.illrock.driveplayer.drive.DriveApi
import com.illrock.driveplayer.drive.DriveHttp
import com.illrock.driveplayer.playback.PlayerConnection

/** Manual dependency container – simple and explicit, no DI framework needed. */
class AppContainer(app: Application) {
    val authManager = AuthManager(app)
    val okHttpClient = DriveHttp.createClient(authManager)
    val driveApi = DriveApi(okHttpClient)
    val favorites = FavoriteFolderStore(app)
    val database = AppDatabase.create(app)
    val covers = CoverStore(app)
    val scanner = LibraryScanner(driveApi, database.library(), TagReader(driveApi), covers)
    val library = LibraryRepository(app, database.library(), favorites)
    val sortPrefs = SortPrefs(app)
    val playlists = PlaylistRepository(database.playlists())
    val queueStore = QueueStore(app)
    val player = PlayerConnection(app) { fileId -> library.tracksById.value[fileId] }
}

class IllrockApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
