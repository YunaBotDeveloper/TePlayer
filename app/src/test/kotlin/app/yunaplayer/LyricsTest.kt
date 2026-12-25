package app.yunaplayer

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsTest {
    @Test
    fun readsTimes() {
        val lines = Lyrics.timed("[ar:Someone]\n[00:12.50] First\r\n[01:02.125][00:20]Again\n[00:15.00]\n[00:30.1] <00:30.10> Two <00:30.90> words\nno time")
        assertEquals(
            listOf(LyricLine(12500, "First"), LyricLine(15000, ""), LyricLine(20000, "Again"), LyricLine(30100, "Two words", listOf(Word(30100, 3), Word(30900, 9))), LyricLine(62125, "Again")),
            lines,
        )
        assertEquals(listOf(-1, 0, 1, 4), listOf(12499L, 12500L, 19999L, 999999L).map(lines::lineAt))
        assertEquals(-1, listOf(LyricLine(null, "First")).lineAt(5000))
    }

    @Test
    fun readsWords() {
        val line = Lyrics.timed("[00:01.00]<00:01.00>Em <00:01.50>là  <00:02.00>ai, <00:03.00>").single()
        assertEquals("Em là ai,", line.text)
        assertEquals(listOf(0, 2, 5, 9, 9), listOf(999L, 1000L, 1999L, 2000L, 9000L).map(line::sung))
        assertEquals("말해줘", Lyrics.timed("[00:01.00]<00:01.00>말해<00:01.50>줘").single().text)
        assertEquals("a line that is sung twice", listOf(0, 0), Lyrics.timed("[00:01.00][00:09.00]<00:01.00>Again").map { it.sung(9999) })

        val both = Lyrics.timed("[00:01.00]<00:01.00>Poor <00:02.00>boy <00:03.00>\n[00:02.50]<00:02.50>(Ooh) <00:02.90>\n[00:04.00]<00:04.00>(Galileo) <00:05.00>")
        assertEquals(listOf("Poor boy", "(Galileo)"), Lyrics.withoutBacking(both).map { it.text })
    }

    @Test
    fun findsTheSameSongForWords() {
        fun hit(id: String, title: String, artist: String, length: Double) = """{"isrc": "$id", "title": "$title", "artist": "$artist", "duration": $length}"""
        fun same(title: String, artist: String, vararg hits: String) = Lyrics.same(JSONArray(hits.joinToString(",", "[", "]")), Song("id", title, artist, 182, ""))

        assertEquals(
            listOf("near", "far"),
            same("Bên Trên (Official Audio)", "Tăng Duy Đân", hit("far", "Bên Trên", "Tang Duy Dan, Another", 184.0), hit("near", "Ben Tren (Remastered 2011)", "Tăng Duy Đân", 182.5)),
        )
        assertEquals(
            emptyList<String>(),
            same("Waiting", "MONO", hit("other", "Waiting", "Monomy", 182.0), hit("live", "Waiting (Live)", "MONO", 182.0), hit("long", "Waiting", "MONO", 190.0), """{"isrc": "none", "title": null, "artist": null}"""),
        )
    }

    @Test
    fun choosesTheSameRecording() {
        fun song(length: String, timed: String?, plain: String?) =
            """{"duration": $length, "syncedLyrics": ${timed?.let { "\"$it\"" }}, "plainLyrics": ${plain?.let { "\"$it\"" }}}"""
        fun choose(vararg songs: String) = Lyrics.choose(JSONArray(songs.joinToString(",", "[", "]")), 200)

        val remix = song("300.0", "[00:01.00] Remix", "Remix")
        val plain = song("200.0", null, "One\\n\\nTwo")
        assertEquals(listOf(LyricLine(1000, "Near")), choose(remix, plain, song("204", "[00:01.00] Far", null), song("201.5", "[00:01.00] Near", null)))
        assertEquals(listOf("One", "", "Two").map { LyricLine(null, it) }, choose(remix, song("null", "[00:01.00] No length", null), plain))
        assertEquals("an instrumental", emptyList<LyricLine>(), choose(remix, song("200.0", null, null)))
        assertEquals(emptyList<LyricLine>(), choose())
    }

    @Test
    fun leavesOutAdditionsToTheTitle() {
        assertEquals("Get Lucky", Lyrics.plainTitle("Get Lucky (feat. Pharrell Williams)"))
        assertEquals("A - B", Lyrics.plainTitle("A - B (Official Video) [4K Remaster]"))
        assertEquals("Hello (Live)", Lyrics.plainTitle("Hello (Live)"))
        assertEquals("(Official Audio)", Lyrics.plainTitle("(Official Audio)"))
    }
}
