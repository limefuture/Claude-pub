package com.illrock.driveplayer

import android.app.Application
import com.illrock.driveplayer.auth.AuthManager
import com.illrock.driveplayer.data.FavoriteFolderStore
import com.illrock.driveplayer.drive.DriveApi
import com.illrock.driveplayer.drive.DriveHttp
import com.illrock.driveplayer.playback.PlayerConnection

/** Manual dependency container – simple and explicit, no DI framework needed. */
class AppContainer(app: Application) {
    val authManager = AuthManager(app)
    val okHttpClient = DriveHttp.createClient(authManager)
    val driveApi = DriveApi(okHttpClient)
    val player = PlayerConnection(app)
    val favorites = FavoriteFolderStore(app)
}

class IllrockApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
