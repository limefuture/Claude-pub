package com.illrock.driveplayer

import android.app.Application
import com.illrock.driveplayer.auth.AuthManager
import com.illrock.driveplayer.drive.DriveApi
import com.illrock.driveplayer.drive.DriveHttp
import com.illrock.driveplayer.player.PlayerManager

/** Manual dependency container – simple and explicit, no DI framework needed. */
class AppContainer(app: Application) {
    val authManager = AuthManager(app)
    val okHttpClient = DriveHttp.createClient(authManager)
    val driveApi = DriveApi(okHttpClient)
    val playerManager by lazy { PlayerManager(app, okHttpClient) }
}

class IllrockApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
