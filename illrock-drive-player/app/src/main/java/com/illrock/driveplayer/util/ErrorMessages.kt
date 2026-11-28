package com.illrock.driveplayer.util

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import com.illrock.driveplayer.auth.AuthRequiredException
import com.illrock.driveplayer.drive.DriveHttpException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Turns any failure into a short Hungarian message suitable for the UI. */
fun Throwable.toUserMessage(): String {
    var t: Throwable? = this
    while (t != null) {
        when (t) {
            is AuthRequiredException -> return "A bejelentkezés lejárt. Kérlek, jelentkezz be újra."
            is UnknownHostException, is ConnectException ->
                return "Nincs internetkapcsolat. Ellenőrizd a Wi-Fi-t vagy a mobilnetet."
            is SocketTimeoutException -> return "A kapcsolat túl lassú vagy megszakadt. Próbáld újra."
            is SSLException -> return "Biztonságos kapcsolat nem jött létre. Próbáld újra később."
            is DriveHttpException -> return driveHttpMessage(t.code)
            is HttpDataSource.InvalidResponseCodeException -> return driveHttpMessage(t.responseCode)
        }
        t = t.cause
    }
    return "Váratlan hiba történt: ${this.message ?: this::class.java.simpleName}"
}

fun driveHttpMessage(code: Int): String = when (code) {
    401 -> "A bejelentkezés lejárt. Kérlek, jelentkezz be újra."
    403 -> "A Google Drive megtagadta a hozzáférést ehhez a fájlhoz (403)."
    404 -> "A fájl vagy mappa nem található a Drive-on (lehet, hogy törölték)."
    416 -> "A fájl nem olvasható (hibás tartománykérés)."
    429 -> "Túl sok kérés a Google Drive felé. Várj egy kicsit, és próbáld újra."
    in 500..599 -> "A Google Drive jelenleg nem elérhető ($code). Próbáld újra később."
    else -> "Google Drive hiba ($code)."
}

/** Player errors → Hungarian. */
fun PlaybackException.toUserMessage(): String {
    // Network/auth causes first – they are the most common with streaming.
    cause?.let { c ->
        val msg = c.toUserMessage()
        if (!msg.startsWith("Váratlan")) return msg
    }
    return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "Nincs internetkapcsolat. Ellenőrizd a Wi-Fi-t vagy a mobilnetet."
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "A Drive nem adta ki a fájlt. Próbáld újra."
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "A fájl nem található a Drive-on."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
            "Ez a fájl nem játszható le (nem támogatott vagy sérült formátum)."
        else -> "Lejátszási hiba: $errorCodeName"
    }
}
