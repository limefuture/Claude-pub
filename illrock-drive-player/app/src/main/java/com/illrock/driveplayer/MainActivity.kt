package com.illrock.driveplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.illrock.driveplayer.auth.AuthState
import com.illrock.driveplayer.auth.SignInResult
import com.illrock.driveplayer.ui.login.LoginScreen
import com.illrock.driveplayer.ui.shell.AppShell
import com.illrock.driveplayer.ui.theme.IllrockTheme
import com.illrock.driveplayer.ui.CrashReportDialog
import com.illrock.driveplayer.ui.CrashReportScreen
import com.illrock.driveplayer.util.CrashReporter
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Bumped whenever the notification asks us to show the full player. */
    private val openPlayerRequests = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        val app = application as IllrockApp
        val container = app.containerOrNull
        setContent {
            IllrockTheme {
                var report by remember { mutableStateOf(CrashReporter.pending(this)) }
                if (container == null) {
                    // Start-up failed: show only the report (nothing else can work).
                    CrashReportScreen(report ?: "Ismeretlen indítási hiba.", onClose = { finish() })
                } else {
                    AppRoot(container, this, openPlayerRequests.intValue)
                    report?.let { text ->
                        CrashReportDialog(text, onDismiss = { CrashReporter.clear(this); report = null })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) openPlayerRequests.intValue++
    }

    override fun onStart() {
        super.onStart()
        (application as IllrockApp).containerOrNull?.player?.connect()
    }

    override fun onStop() {
        (application as IllrockApp).containerOrNull?.player?.disconnect()
        super.onStop()
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "open_player"
    }
}

@Composable
private fun AppRoot(container: AppContainer, activity: ComponentActivity, openPlayerRequests: Int) {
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

    // Android 13+: ask once for notification permission so the playback notification is shown.
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(authState is AuthState.SignedOut) {
        if (authState !is AuthState.SignedOut && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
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
        else -> AppShell(
            container = container,
            email = when (s) {
                is AuthState.SignedIn -> s.email
                is AuthState.NeedsConsent -> s.email
            },
            needsConsent = s is AuthState.NeedsConsent,
            openPlayerRequests = openPlayerRequests,
            onReconnect = {
                if (s is AuthState.NeedsConsent) {
                    consentLauncher.launch(IntentSenderRequest.Builder(s.pendingIntent.intentSender).build())
                } else signIn()
            },
            onSignOut = {
                scope.launch {
                    container.player.clearQueue()
                    auth.signOut(activity)
                }
            },
        )
    }
}
