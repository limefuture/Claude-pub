package com.illrock.driveplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.illrock.driveplayer.auth.AuthState
import com.illrock.driveplayer.auth.SignInResult
import com.illrock.driveplayer.ui.browser.BrowserScreen
import com.illrock.driveplayer.ui.login.LoginScreen
import com.illrock.driveplayer.ui.theme.IllrockTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as IllrockApp).container
        setContent {
            IllrockTheme { AppRoot(container, this) }
        }
    }
}

@Composable
private fun AppRoot(container: AppContainer, activity: ComponentActivity) {
    val auth = container.authManager
    val authState by auth.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    // Launches Google's consent screen and feeds the result back to AuthManager.
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        busy = false
        message = when (val r = auth.handleAuthorizationResult(result.data)) {
            is SignInResult.Error -> r.message
            SignInResult.Cancelled -> "A Drive-hozzáférés engedélyezése nélkül az app nem tudja olvasni a zenéidet."
            else -> null
        }
    }

    fun signIn() {
        busy = true
        message = null
        scope.launch {
            when (val r = auth.signIn(activity)) {
                SignInResult.Success -> busy = false
                is SignInResult.NeedsResolution ->
                    consentLauncher.launch(IntentSenderRequest.Builder(r.pendingIntent.intentSender).build())
                is SignInResult.Error -> { busy = false; message = r.message }
                SignInResult.Cancelled -> busy = false
            }
        }
    }

    when (val s = authState) {
        AuthState.SignedOut -> LoginScreen(busy = busy, message = message, onSignIn = ::signIn)
        else -> BrowserScreen(
            container = container,
            needsConsent = s is AuthState.NeedsConsent,
            email = when (s) {
                is AuthState.SignedIn -> s.email
                is AuthState.NeedsConsent -> s.email
            },
            onReconnect = {
                if (s is AuthState.NeedsConsent) {
                    consentLauncher.launch(IntentSenderRequest.Builder(s.pendingIntent.intentSender).build())
                } else signIn()
            },
            onSignOut = {
                scope.launch {
                    container.playerManager.player.stop()
                    container.playerManager.player.clearMediaItems()
                    auth.signOut(activity)
                }
            },
        )
    }
}
