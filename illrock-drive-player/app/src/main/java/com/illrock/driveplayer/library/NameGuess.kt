package com.illrock.driveplayer.library

/** Guesses track info from "01 - Artist - Title.mp3" style names and the folder layout. */
object NameGuess {
    data class Guess(val title: String, val artist: String?, val trackNumber: Int?)

    private val leadingNumber = Regex("^\\s*(\\d{1,3})(?:\\s*[-._)]\\s*|\\s+)(.+)$")

    fun fromFileName(fileName: String): Guess {
        var base = fileName.substringBeforeLast('.').replace('_', ' ').trim()
        var track: Int? = null
        leadingNumber.find(base)?.let { m ->
            track = m.groupValues[1].toIntOrNull()
            base = m.groupValues[2].trim()
        }
        val parts = base.split(" - ", " – ", limit = 2)
        return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            Guess(title = parts[1].trim(), artist = parts[0].trim(), trackNumber = track)
        } else Guess(title = base.ifBlank { fileName }, artist = null, trackNumber = track)
    }
}
