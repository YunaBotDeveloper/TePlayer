package app.yunaplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistsTest {
    private fun song(id: String, artist: String, cover: String = "") = Song(id, id, artist, 1, cover)

    @Test fun mostSongsFirstWithACoverIfThereIsOne() {
        val songs = listOf(song("a", "One"), song("b", "Two"), song("c", "Two", "cover"), song("d", ""))
        assertEquals(listOf("c", "a"), favourites(songs).map { it.id })
    }
}
