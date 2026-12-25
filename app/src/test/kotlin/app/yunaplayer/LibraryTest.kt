package app.yunaplayer

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "library.json") }
    private val rain = Song("aaaaaaaaaaa", "Đêm Mưa \"live\"", "Nguyễn Văn Ánh", 211, "https://example.com/a=w120-h120")
    private val moon = Song("bbbbbbbbbbb", "月 🌙\n\\", "", 65, "")

    @Before fun start() = Library.open(file)

    /** Reads the file again, as after closing the app. Opening another file first also waits for the last change to be saved. */
    private fun restart() {
        Library.open(File(folder.root, "other.json"))
        Library.open(file)
    }

    @Test fun keepsEverythingAfterARestart() {
        Library.toggleLike(rain)
        Library.toggleLike(moon)
        val id = Library.create("Đêm", listOf(rain))
        Library.add(id, moon)
        val before = Library.playlists
        restart()
        assertEquals(before, Library.playlists)
        assertEquals(listOf(moon, rain), Library.playlists.first().songs) // newest first
        assertEquals(listOf(rain, moon), Library.playlists.last().songs)
        assertNull(Library.problem)
    }

    @Test fun changesOnlyTheRightPlaylist() {
        val a = Library.create("a", listOf(rain, moon))
        val b = Library.create("b", listOf(rain, moon))
        Library.add(a, rain) // already in there
        Library.remove(a, moon)
        Library.rename(b, "c")
        Library.toggleLike(moon)
        Library.toggleLike(moon)
        assertFalse(Library.isLiked(moon))
        assertEquals(listOf(Playlist(0, "Liked songs", emptyList()), Playlist(a, "a", listOf(rain)), Playlist(b, "c", listOf(rain, moon))), Library.playlists)
        Library.delete(a)
        restart()
        assertEquals(listOf("Liked songs", "c"), Library.playlists.map { it.name })
    }

    @Test fun keepsAFileItCannotRead() {
        file.writeText("[{\"id\":0,\"na") // cut off
        restart()
        assertNotNull(Library.problem)
        Library.toggleLike(rain)
        restart()
        assertTrue(Library.isLiked(rain))
        assertEquals("[{\"id\":0,\"na", File(folder.root, "library.json.broken").readText())
    }

    @Test fun saysWhenAChangeIsNotSaved() {
        File(folder.root, "library.json.new").mkdir() // nothing can be written there
        Library.toggleLike(rain)
        Library.open(File(folder.root, "library.json")) // still the same file, so nothing is read again
        assertTrue(Library.isLiked(rain))
        Thread.sleep(300)
        assertNotNull(Library.problem)
    }
}
