package com.illrock.driveplayer.tags

/** Everything we learn about a file from its header bytes. All fields optional. */
class TagInfo {
    var title: String? = null
    var artist: String? = null
    var album: String? = null
    var albumArtist: String? = null
    var trackNumber: Int? = null
    var discNumber: Int? = null
    var year: Int? = null
    var genre: String? = null
    var durationMs: Long? = null
    var sampleRate: Int? = null
    var bitrateKbps: Int? = null
    var rgTrackGain: Float? = null
    var rgTrackPeak: Float? = null
    var rgAlbumGain: Float? = null
    var rgAlbumPeak: Float? = null
    var picture: ByteArray? = null
    /** APIC/PICTURE type; 3 = front cover is preferred. */
    var pictureType: Int = -1

    fun offerPicture(bytes: ByteArray, type: Int) {
        if (bytes.isEmpty()) return
        if (picture == null || (type == 3 && pictureType != 3)) { picture = bytes; pictureType = type }
    }

    /** Vorbis-comment / freeform style key=value. */
    fun applyField(rawKey: String, rawValue: String) {
        val value = rawValue.trim().trimEnd('\u0000')
        if (value.isEmpty()) return
        when (rawKey.trim().uppercase()) {
            "TITLE" -> title = title ?: value
            "ARTIST" -> artist = artist?.let { "$it; $value" } ?: value
            "ALBUM" -> album = album ?: value
            "ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST" -> albumArtist = albumArtist ?: value
            "TRACKNUMBER", "TRACK" -> trackNumber = trackNumber ?: leadingInt(value)
            "DISCNUMBER", "DISC" -> discNumber = discNumber ?: leadingInt(value)
            "DATE", "YEAR", "ORIGINALDATE" -> year = year ?: yearOf(value)
            "GENRE" -> genre = genre ?: value
            "REPLAYGAIN_TRACK_GAIN" -> rgTrackGain = parseGain(value)
            "REPLAYGAIN_TRACK_PEAK" -> rgTrackPeak = value.toFloatOrNull()
            "REPLAYGAIN_ALBUM_GAIN" -> rgAlbumGain = parseGain(value)
            "REPLAYGAIN_ALBUM_PEAK" -> rgAlbumPeak = value.toFloatOrNull()
        }
    }

    companion object {
        fun leadingInt(s: String): Int? = Regex("^\\s*(\\d+)").find(s)?.groupValues?.get(1)?.toIntOrNull()
        fun yearOf(s: String): Int? = Regex("(\\d{4})").find(s)?.groupValues?.get(1)?.toIntOrNull()
        /** "-6.54 dB" → -6.54 */
        fun parseGain(s: String): Float? = Regex("[-+]?\\d+(\\.\\d+)?").find(s.replace(',', '.'))?.value?.toFloatOrNull()
    }
}
