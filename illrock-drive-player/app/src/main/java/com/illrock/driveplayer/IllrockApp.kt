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
import com.illrock.driveplayer.util.CrashReporter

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
    private var _container: AppContainer? = null

    /** Null only if start-up itself failed (then MainActivity shows the crash report). */
    val containerOrNull: AppContainer? get() = _container
    val container: AppContainer get() = _container ?: error("App start-up failed")

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        _container = try {
            AppContainer(this)
        } catch (t: Throwable) {
            CrashReporter.record(this, t)
            null
        }
    }
}
