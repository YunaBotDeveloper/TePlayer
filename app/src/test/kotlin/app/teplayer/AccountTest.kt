package app.teplayer

import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountTest {
    @Test
    fun signsLikeABrowser() {
        // printf '1766540000 fake-secret/1 https://music.youtube.com' | sha1sum
        assertEquals(
            "SAPISIDHASH 1766540000_403085a15b5f79f8529cced6a69726aa39320b32",
            Account.sign("SID=a; __Secure-3PAPISID=fake-secret/1; SAPISID=b", 1766540000),
        )
    }

    @Test
    fun readsPlaylistsAndSongs() {
        val road = """{"title": {"runs": [{"text": "Road "}, {"text": "trip", "navigationEndpoint": {"browseEndpoint": {"browseId": "VLPL1"}}}]}}"""
        assertEquals("Road trip" to "https://music.youtube.com/playlist?list=PL1", Account.toPlaylist(JSONObject(road)))
        assertNull(Account.toPlaylist(JSONObject("""{"title": {"runs": [{"text": "New playlist"}]}}""")))

        fun song(id: String, length: String) = JSONObject(
            """{"playlistItemData": {"videoId": "$id"}, "flexColumns": [
                {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Title"}]}}},
                {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "A"}, {"text": " & "}, {"text": "B"}]}}}],
                "fixedColumns": [{"musicResponsiveListItemFixedColumnRenderer": {"text": {"runs": [{"text": "$length"}]}}}],
                "thumbnail": {"musicThumbnailRenderer": {"thumbnail": {"thumbnails": [{"url": "small"}, {"url": "https://i.ytimg.com/vi/x/sd.jpg"}]}}}}"""
        )
        assertEquals(Song("x", "Title", "A & B", 3723, "https://i.ytimg.com/vi/x/mqdefault.jpg"), Account.toSong(song("x", "1:02:03")))
        assertNull("a deleted video", Account.toSong(song("", "3:00")))

        val column = """{"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "%s"}]}}}"""
        val shared = song("x", "").apply { remove("fixedColumns"); getJSONArray("flexColumns").put(JSONObject(column.format("3:30"))) }
        assertEquals("in a playlist with collaborators", 210L, Account.toSong(shared)?.seconds)
        shared.getJSONArray("flexColumns").put(2, JSONObject(column.format("1989")))
        assertNull("an album is not a length", Account.toSong(shared))
    }

    @Test
    fun readsTheRadio() {
        fun song(id: String, more: String = "") = """{"playlistPanelVideoRenderer": {"videoId": "$id", "title": {"runs": [{"text": "Title"}]},
            "longBylineText": {"runs": [{"text": "A"}, {"text": " • "}, {"text": "2M views"}]}, "shortBylineText": {"runs": [{"text": "A"}]},
            "lengthText": {"runs": [{"text": "3:24"}]}, "thumbnail": {"thumbnails": [{"url": "https://i.ytimg.com/vi/$id/sd.jpg"}]} $more}}"""
        val expected = Song("x", "Title", "A", 204, "https://i.ytimg.com/vi/x/mqdefault.jpg")
        assertEquals(expected, Account.toRadioSong(JSONObject(song("x"))))
        val both = """{"playlistPanelVideoWrapperRenderer": {"counterpart": [{"counterpartRenderer": ${song("video")}}], "primaryRenderer": ${song("x")}}}"""
        assertEquals("not its video", expected, Account.toRadioSong(JSONObject(both)))
        assertNull("can't be played", Account.toRadioSong(JSONObject(song("x", """, "unplayableText": {}"""))))
        assertNull("not a song", Account.toRadioSong(JSONObject("""{"automixPreviewVideoRenderer": {}}""")))
    }

    @Test
    fun readsSuggestions() {
        val answer = """{"contents": [{"searchSuggestionsSectionRenderer": {"contents": [
            {"searchSuggestionRenderer": {"suggestion": {"runs": [{"text": "never gon", "bold": true}, {"text": "na give you up"}]}}},
            {"musicResponsiveListItemRenderer": {}}]}}]}"""
        assertEquals(listOf("never gonna give you up"), Account.toSuggestions(JSONObject(answer)))
    }

    @Test
    fun readsTheStartPage() {
        val page = """{"contents": [{"musicCarouselShelfRenderer": {
            "header": {"musicCarouselShelfBasicHeaderRenderer": {"title": {"runs": [{"text": "Quick "}, {"text": "picks"}]}}},
            "contents": [
                {"musicResponsiveListItemRenderer": {"playlistItemData": {"videoId": "line"}}},
                {"musicTwoRowItemRenderer": {"navigationEndpoint": {"watchEndpoint": {"videoId": "cover"}}}},
                {"musicTwoRowItemRenderer": {"navigationEndpoint": {"browseEndpoint": {"browseId": "VLalbum"}}}}]}}]}"""
        assertEquals(listOf("Quick picks" to listOf("line", "cover")), Account.toShelves(JSONObject(page)))
    }

    @Test
    fun keepsEarlierSearches() {
        assertEquals(listOf("B", "a"), listOf("a", "b").withNewest(" B "))
        assertEquals("one line each", listOf("a b"), emptyList<String>().withNewest("a\nb"))
        assertEquals(50, List(50) { "$it" }.withNewest("new").size)
        assertEquals("an empty file is one empty line", listOf("a"), listOf("").withNewest("a"))
    }

    /** Premium sound that can't come any more must fail at once, a retry would only be silence. */
    @Test
    fun playsLikeAGuestAfterSigningOut() {
        assertNull("from the start", Account.audio("x"))
        assertThrows("in the middle", FileNotFoundException::class.java) { Account.audio("x", 141) }
    }

    /** Talks to the real YouTube. If this fails, the music stops after the last song of a list. */
    @Test
    fun findsSongsToGoOnWith() {
        val songs = runBlocking { Account.radio("dQw4w9WgXcQ") }
        assertTrue("only ${songs.size} songs", songs.size > 20)
    }

    /** Talks to the real YouTube. If this fails, the search box only offers earlier searches. */
    @Test
    fun suggestsSearches() {
        val found = runBlocking { Account.suggestions("never gon") }
        assertTrue("$found", "never gonna give you up" in found)
    }

    /** Talks to the real YouTube. If this fails, the start page only shows what is similar to the played songs. */
    @Test
    fun findsTheStartPage() {
        val shelves = runBlocking { Account.home() }
        assertTrue("$shelves", shelves.isNotEmpty() && shelves.all { it.title.isNotEmpty() && it.songs.all { song -> song.seconds > 0 } })
    }

    /** Talks to the real YouTube, like [YouTubeTest]. If this fails, YouTube changed its pages and private playlists break too. */
    @Test
    fun readsARealPlaylist() {
        val (name, songs) = Account.playlist("PLzCxunOM5WFKuAxdcjmqRCXcxBZfhGc7l") // public and free music, a private one looks the same
        assertTrue("$name, only ${songs.size} songs", name != "Playlist" && songs.size > 25)
    }
}
