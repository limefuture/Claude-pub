package com.illrock.driveplayer.tags

import com.illrock.driveplayer.library.NameGuess
import com.illrock.driveplayer.sort.NaturalOrder
import com.illrock.driveplayer.sort.SortField
import com.illrock.driveplayer.sort.SortSpec
import com.illrock.driveplayer.sort.SortableFile
import com.illrock.driveplayer.sort.comparatorFor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the Range-based tag parsers against real files generated with ffmpeg (8 s, tagged). */
class TagReaderTest {
    private fun bytes(name: String) = javaClass.classLoader!!.getResourceAsStream("audio/$name")!!.readBytes()

    private fun read(name: String): TagReader.Result = runBlocking {
        val data = bytes(name)
        val src = RangeSource({ a, b -> data.copyOfRange(a.toInt(), minOf(b + 1, data.size.toLong()).toInt()) }, data.size.toLong())
        TagReader(null).read(src, name.substringAfterLast('.'))
    }

    private fun assertTagged(r: TagReader.Result, cover: Boolean, checkTrackAndGenre: Boolean = true) {
        val t = r.tags
        assertEquals("Teszt_Cím", t.title)
        assertEquals("illrock", t.artist)
        assertEquals("Próba_Album", t.album)
        assertEquals(2024, t.year)
        if (checkTrackAndGenre) {
            assertEquals(3, t.trackNumber)
            assertEquals("Hip-Hop", t.genre)
        }
        val d = t.durationMs
        assertNotNull("duration", d)
        assertTrue("duration ≈ 8 s but was $d", d!! in 7_700..8_400)
        if (cover) assertNotNull("cover", t.picture) else assertNull(t.picture)
    }

    @Test fun mp3Cbr() { val r = read("cbr.mp3"); assertTagged(r, cover = true); assertEquals(44100, r.tags.sampleRate) }
    @Test fun mp3Vbr() = assertTagged(read("vbr.mp3"), cover = false)
    @Test fun flac() {
        val r = read("t.flac"); assertTagged(r, cover = true)
        assertEquals(-6.5f, r.tags.rgTrackGain!!, 0.01f)
    }
    @Test fun ogg() = assertTagged(read("t.ogg"), cover = false)
    @Test fun opus() = assertTagged(read("t.opus"), cover = false)
    @Test fun m4aMoovAtEnd() = assertTagged(read("t.m4a"), cover = true)
    @Test fun m4aFastStart() = assertTagged(read("fast.m4a"), cover = true)
    @Test fun wav() = assertTagged(read("t.wav"), cover = false)

    @Test fun untaggedMp3StillGetsDuration() {
        val r = read("plain.mp3")
        assertNull(r.tags.title)
        assertTrue("duration was ${r.tags.durationMs}", r.tags.durationMs!! in 7_700..8_400)
    }

    @Test fun onlyHeaderIsDownloadedForBigWav() {
        // Simulate a 50 MB WAV: only the header block must be fetched.
        val head = bytes("t.wav")
        val fake = 50_000_000L
        val r = runBlocking {
            val src = RangeSource({ a, b ->
                ByteArray((b - a + 1).toInt()) { i -> val p = a + i; if (p < head.size) head[p.toInt()] else 0 }
            }, fake)
            TagReader(null).read(src, "wav")
        }
        assertTrue("fetched ${r.bytesFetched}", r.bytesFetched <= 3 * RangeSource.READ_AHEAD)
    }

    @Test fun nameGuess() {
        assertEquals(NameGuess.Guess("Back The Funk", "Becking", 2), NameGuess.fromFileName("02 - Becking - Back The Funk.mp3"))
        assertEquals(NameGuess.Guess("champions leagfue", null, null), NameGuess.fromFileName("champions leagfue.wav"))
        assertEquals(NameGuess.Guess("Intro", null, 1), NameGuess.fromFileName("01. Intro.flac"))
    }

    private data class F(override val sortName: String, override val sortModified: String?, override val sortCreated: String?, override val sortSize: Long?) : SortableFile

    @Test fun sorting() {
        assertTrue(NaturalOrder.compare("Track 2", "Track 10") < 0)
        assertTrue(NaturalOrder.compare("árvíz", "Zene") < 0)
        val files = listOf(
            F("b", "2024-03-01T00:00:00Z", "2020-01-01T00:00:00Z", 300),
            F("a", "2024-01-01T00:00:00Z", "2022-01-01T00:00:00Z", null),
            F("c", null, "2021-01-01T00:00:00Z", 100),
        )
        fun names(spec: SortSpec) = files.sortedWith(comparatorFor(spec)).map { it.sortName }
        assertEquals(listOf("a", "b", "c"), names(SortSpec(SortField.NAME, true)))
        assertEquals(listOf("c", "b", "a"), names(SortSpec(SortField.NAME, false)))
        assertEquals(listOf("a", "b", "c"), names(SortSpec(SortField.MODIFIED, true)))   // missing last
        assertEquals(listOf("b", "a", "c"), names(SortSpec(SortField.MODIFIED, false)))  // missing still last
        assertEquals(listOf("b", "c", "a"), names(SortSpec(SortField.CREATED, true)))
        assertEquals(listOf("c", "b", "a"), names(SortSpec(SortField.SIZE, true)))
        assertEquals(listOf("b", "c", "a"), names(SortSpec(SortField.SIZE, false)))
    }
}
