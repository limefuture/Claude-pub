package com.illrock.driveplayer.drive

/** Supported audio formats, matched by file extension and/or MIME type. */
object AudioFormats {
    val extensions = setOf("mp3", "flac", "m4a", "aac", "mp4", "ogg", "oga", "opus", "wav")

    private val mimeTypes = setOf(
        "audio/mpeg", "audio/mp3", "audio/flac", "audio/x-flac",
        "audio/mp4", "audio/x-m4a", "audio/m4a", "audio/aac", "audio/x-aac", "audio/aacp",
        "audio/ogg", "application/ogg", "audio/opus", "audio/vorbis",
        "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave",
    )

    fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()

    fun isSupported(name: String, mimeType: String?): Boolean {
        val ext = extensionOf(name)
        // Drive sometimes reports "application/octet-stream" — trust the extension then.
        if (ext in extensions) return ext != "mp4" || mimeType?.startsWith("audio/") == true
        return mimeType != null && mimeType.lowercase() in mimeTypes
    }

    /** Looks like audio but in a format we don't play (e.g. .wma, .ape). */
    fun isUnsupportedAudio(name: String, mimeType: String?): Boolean =
        mimeType?.startsWith("audio/") == true && !isSupported(name, mimeType)
}
