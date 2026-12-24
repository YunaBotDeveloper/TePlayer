package app.teplayer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/** A song on YouTube Music. [id] is its video id, [cover] a link to a small picture, or empty. */
data class Song(val id: String, val title: String, val artist: String, val seconds: Long, val cover: String)

/** No song is in it twice. */
data class Playlist(val id: Int, val name: String, val songs: List<Song>)

/** The liked songs and playlists, kept in one file on the phone. Everything here is for the main thread. */
object Library {
    const val LIKED = 0
    private val empty = listOf(Playlist(LIKED, "Liked songs", emptyList()))
    private val disk = Executors.newSingleThreadExecutor() // one thread, so that an older state never replaces a newer one
    private var file: File? = null

    /** The first one is always the liked songs, newest first. */
    var playlists by mutableStateOf(empty)
        private set

    /** What to tell the user when the library could not be read or saved. */
    var problem by mutableStateOf<String?>(null)
        private set

    fun open(file: File) {
        if (file == this.file) return // the screen was closed and opened again, the songs in memory are the newest
        this.file = file
        problem = null
        playlists = try {
            disk.submit<List<Playlist>> { if (file.exists()) fromJson(file.readText()) else empty }.get()
        } catch (e: Exception) {
            val copy = File("${file.path}.broken")
            file.renameTo(copy) // or the next change would replace it
            problem = "Your library could not be read, so it starts empty. The old file is kept as ${copy.name}."
            empty
        }
    }

    fun isLiked(song: Song) = playlists.first().songs.any { it.id == song.id }

    fun toggleLike(song: Song) = if (isLiked(song)) remove(LIKED, song) else add(LIKED, song)

    /** Does nothing if the song is already in there. */
    fun add(playlist: Int, song: Song) = edit(playlist) {
        when {
            it.songs.any { other -> other.id == song.id } -> it
            playlist == LIKED -> it.copy(songs = listOf(song) + it.songs)
            else -> it.copy(songs = it.songs + song)
        }
    }

    fun remove(playlist: Int, song: Song) = edit(playlist) { it.copy(songs = it.songs.filter { other -> other.id != song.id }) }

    fun rename(playlist: Int, name: String) = edit(playlist) { it.copy(name = name) }

    /** Returns the id of the new playlist. */
    fun create(name: String, songs: List<Song> = emptyList()): Int {
        val id = playlists.maxOf { it.id } + 1
        save(playlists + Playlist(id, name, songs))
        return id
    }

    fun delete(playlist: Int) {
        require(playlist != LIKED)
        save(playlists.filter { it.id != playlist })
    }

    /** Copies a playlist or album from YouTube and returns its new id. An IOException has a message for the user. */
    suspend fun addFromLink(link: String): Int {
        val (name, songs) = online { YouTube.playlist(link) }
        return create(name, songs)
    }

    private fun edit(playlist: Int, change: (Playlist) -> Playlist) = save(playlists.map { if (it.id == playlist) change(it) else it })

    private fun save(changed: List<Playlist>) {
        playlists = changed
        val file = file ?: return
        disk.execute {
            problem = try {
                // written next to the old file first, so that a full disk or an empty battery can't destroy it
                val new = File("${file.path}.new")
                FileOutputStream(new).use {
                    it.write(toJson(changed).toByteArray())
                    it.fd.sync()
                }
                if (new.renameTo(file)) null else throw IOException("the file could not be replaced")
            } catch (e: IOException) {
                "Your last change is not saved: ${e.message}"
            }
        }
    }

    private fun toJson(playlists: List<Playlist>) = JSONArray(
        playlists.map { playlist ->
            val songs = playlist.songs.map {
                JSONObject().put("id", it.id).put("title", it.title).put("artist", it.artist).put("seconds", it.seconds).put("cover", it.cover)
            }
            JSONObject().put("id", playlist.id).put("name", playlist.name).put("songs", JSONArray(songs))
        }
    ).toString()

    private fun fromJson(text: String): List<Playlist> = JSONArray(text).objects().map { playlist ->
        val songs = playlist.getJSONArray("songs").objects().map {
            Song(it.getString("id"), it.getString("title"), it.getString("artist"), it.getLong("seconds"), it.getString("cover"))
        }
        Playlist(playlist.getInt("id"), playlist.getString("name"), songs)
    }.also { require(it.first().id == LIKED) }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
}
