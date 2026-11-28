package com.illrock.driveplayer.drive

import com.illrock.driveplayer.auth.AuthManager
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.util.concurrent.TimeUnit

object DriveHttp {
    const val API_BASE = "https://www.googleapis.com/drive/v3"

    fun mediaUrl(fileId: String) = "$API_BASE/files/$fileId?alt=media"

    /** One shared client: used by the Drive API calls and by ExoPlayer's OkHttpDataSource. */
    fun createClient(auth: AuthManager): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(AuthInterceptor(auth))
        .authenticator(TokenRefreshAuthenticator(auth))
        .build()
}

/** Adds "Authorization: Bearer <token>" to every googleapis.com request. */
private class AuthInterceptor(private val auth: AuthManager) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.host.endsWith("googleapis.com") || request.header("Authorization") != null) {
            return chain.proceed(request)
        }
        val token = auth.getAccessTokenBlocking()
        return chain.proceed(request.newBuilder().header("Authorization", "Bearer $token").build())
    }
}

/** On HTTP 401 the token has expired/been revoked: fetch a fresh one silently and retry once. */
private class TokenRefreshAuthenticator(private val auth: AuthManager) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.header("Authorization") == null) return null
        if (response.priorResponse != null) return null // already retried once
        val fresh = auth.getAccessTokenBlocking(forceRefresh = true)
        return response.request.newBuilder().header("Authorization", "Bearer $fresh").build()
    }
}
