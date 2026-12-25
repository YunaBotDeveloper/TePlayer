package app.yunaplayer

import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Talks to the real YouTube. If playback breaks, run this first: when it fails, update NewPipeExtractor. */
class YouTubeTest {
    @Test
    fun findsASongAndReadsItsAudio() {
        val song = YouTube.search("Kevin MacLeod Carefree").first() // free music (CC BY)
        assertTrue("no length for ${song.title}", song.seconds > 0)

        // refused links only fail partway through a song, so read from the middle; the app retries them the same way
        val codes = generateSequence {
            val audio = URL(YouTube.audioUrl("https://music.youtube.com/watch?v=${song.id}")).openConnection() as HttpURLConnection
            audio.setRequestProperty("User-Agent", YouTube.USER_AGENT)
            audio.setRequestProperty("Range", "bytes=2000000-2000999")
            audio.responseCode
        }.take(7)
        assertTrue("every link was refused", codes.any { it == 206 })
    }

    @Test
    fun copiesAPlaylist() {
        val (name, songs) = YouTube.playlist("https://music.youtube.com/playlist?list=RDCLAK5uy_kmPRjHDECIcuVwnKsx2Ng7fyNgFKWNJFs&si=abc")
        assertEquals("The Hit List", name)
        assertTrue("only ${songs.size} songs", songs.size > 25)
    }
}
