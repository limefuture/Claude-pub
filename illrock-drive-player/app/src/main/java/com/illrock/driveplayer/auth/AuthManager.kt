package com.illrock.driveplayer.auth

import android.accounts.Account
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.illrock.driveplayer.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.IOException

/** Thrown when the user must interactively sign in / re-consent. IOException so OkHttp propagates it cleanly. */
class AuthRequiredException(message: String = "Authorization required") : IOException(message)

sealed interface AuthState {
    data object SignedOut : AuthState
    data class SignedIn(val email: String?) : AuthState
    /** Google wants the user to confirm access again (e.g. weekly in OAuth "Testing" mode). */
    data class NeedsConsent(val email: String?, val pendingIntent: PendingIntent) : AuthState
}

sealed interface SignInResult {
    data object Success : SignInResult
    data class NeedsResolution(val pendingIntent: PendingIntent) : SignInResult
    data class Error(val message: String) : SignInResult
    data object Cancelled : SignInResult
}

/**
 * Sign-in with Credential Manager ("Sign in with Google"), then Drive authorization with
 * AuthorizationClient (drive.readonly). Access tokens are cached and refreshed silently;
 * UI is only needed when Google requires renewed consent.
 */
class AuthManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("auth", Context.MODE_PRIVATE)
    private val authClient = Identity.getAuthorizationClient(appContext)
    private val mutex = Mutex()

    @Volatile private var cachedToken: String? = null
    @Volatile private var tokenTimeMs: Long = 0L

    private val _state = MutableStateFlow<AuthState>(
        if (prefs.getBoolean(KEY_SIGNED_IN, false)) AuthState.SignedIn(email) else AuthState.SignedOut
    )
    val state: StateFlow<AuthState> = _state.asStateFlow()

    val email: String? get() = prefs.getString(KEY_EMAIL, null)

    /** Interactive sign-in. Must be called with an Activity context. */
    suspend fun signIn(activity: Activity): SignInResult {
        // Step 1: identify the Google account (Credential Manager). Failure here is not fatal:
        // AuthorizationClient can show its own account picker.
        try {
            val option = GetSignInWithGoogleOption.Builder(BuildConfig.WEB_CLIENT_ID).build()
            val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
            val result = CredentialManager.create(activity).getCredential(activity, request)
            val cred = result.credential
            if (cred is CustomCredential &&
                cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val google = GoogleIdTokenCredential.createFrom(cred.data)
                prefs.edit().putString(KEY_EMAIL, google.id).apply()
            }
        } catch (e: GetCredentialCancellationException) {
            return SignInResult.Cancelled
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No credential available, falling back to authorization picker", e)
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Credential Manager failed, falling back to authorization picker", e)
        }

        // Step 2: ask for Drive access.
        return try {
            val result = authorize()
            if (result.hasResolution()) {
                SignInResult.NeedsResolution(result.pendingIntent!!)
            } else {
                rememberAccount(result)
                storeToken(result.accessToken)
                markSignedIn()
                SignInResult.Success
            }
        } catch (e: ApiException) {
            SignInResult.Error(apiErrorMessage(e))
        } catch (e: IOException) {
            SignInResult.Error("Nincs internetkapcsolat. Ellenőrizd a hálózatot, és próbáld újra.")
        }
    }

    /** Call with the data Intent returned from the consent screen PendingIntent. */
    fun handleAuthorizationResult(data: Intent?): SignInResult = try {
        val result = authClient.getAuthorizationResultFromIntent(data)
        rememberAccount(result)
        storeToken(result.accessToken)
        markSignedIn()
        SignInResult.Success
    } catch (e: ApiException) {
        if (e.statusCode == 16 /* CANCELED */) SignInResult.Cancelled else SignInResult.Error(apiErrorMessage(e))
    }

    /** Returns a valid access token, refreshing silently. Throws [AuthRequiredException] if UI is needed. */
    suspend fun getAccessToken(forceRefresh: Boolean = false): String = mutex.withLock {
        val now = System.currentTimeMillis()
        val cached = cachedToken
        if (!forceRefresh && cached != null && now - tokenTimeMs < TOKEN_MAX_AGE_MS) return cached

        if (_state.value is AuthState.SignedOut) throw AuthRequiredException("Not signed in")

        if (forceRefresh && cached != null) {
            // Drop the stale token from Play services' cache so a fresh one is minted.
            withContext(Dispatchers.IO) {
                runCatching { GoogleAuthUtil.clearToken(appContext, cached) }
            }
            cachedToken = null
        }

        val result = try {
            authorize()
        } catch (e: ApiException) {
            Log.w(TAG, "Silent authorization failed", e)
            throw AuthRequiredException(apiErrorMessage(e))
        }
        if (result.hasResolution()) {
            _state.value = AuthState.NeedsConsent(email, result.pendingIntent!!)
            throw AuthRequiredException("Consent required")
        }
        val token = result.accessToken ?: throw AuthRequiredException("No token")
        storeToken(token)
        if (_state.value !is AuthState.SignedIn) _state.value = AuthState.SignedIn(email)
        token
    }

    /** Blocking variant for OkHttp interceptors (they already run on background threads). */
    fun getAccessTokenBlocking(forceRefresh: Boolean = false): String =
        runBlocking { getAccessToken(forceRefresh) }

    suspend fun signOut(activity: Activity) {
        val token = cachedToken
        cachedToken = null
        withContext(Dispatchers.IO) {
            if (token != null) runCatching { GoogleAuthUtil.clearToken(appContext, token) }
        }
        runCatching { CredentialManager.create(activity).clearCredentialState(ClearCredentialStateRequest()) }
        prefs.edit().clear().apply()
        _state.value = AuthState.SignedOut
    }

    private suspend fun authorize(): AuthorizationResult {
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_READONLY_SCOPE)))
        email?.let { builder.setAccount(Account(it, "com.google")) }
        return authClient.authorize(builder.build()).await()
    }

    @Suppress("DEPRECATION")
    private fun rememberAccount(result: AuthorizationResult) {
        val accountEmail = runCatching { result.toGoogleSignInAccount()?.email }.getOrNull()
        if (accountEmail != null) prefs.edit().putString(KEY_EMAIL, accountEmail).apply()
    }

    private fun storeToken(token: String?) {
        cachedToken = token
        tokenTimeMs = System.currentTimeMillis()
    }

    private fun markSignedIn() {
        prefs.edit().putBoolean(KEY_SIGNED_IN, true).apply()
        _state.value = AuthState.SignedIn(email)
    }

    private fun apiErrorMessage(e: ApiException): String = when (e.statusCode) {
        7 -> "Nincs internetkapcsolat. Ellenőrizd a hálózatot, és próbáld újra."
        10 -> "A Google bejelentkezés nincs jól beállítva (DEVELOPER_ERROR). " +
            "Ellenőrizd a csomagnevet és az SHA-1 ujjlenyomatot a Google Cloud Console-ban."
        16 -> "A bejelentkezés megszakadt."
        else -> "Bejelentkezési hiba (kód: ${e.statusCode})."
    }

    companion object {
        private const val TAG = "AuthManager"
        const val DRIVE_READONLY_SCOPE = "https://www.googleapis.com/auth/drive.readonly"
        private const val KEY_SIGNED_IN = "signed_in"
        private const val KEY_EMAIL = "email"
        // Google access tokens live ~60 min; refresh a bit earlier.
        private const val TOKEN_MAX_AGE_MS = 50 * 60 * 1000L
    }
}
