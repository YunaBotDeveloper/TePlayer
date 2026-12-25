package app.yunaplayer

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException

/** A row of suggested songs. */
data class Shelf(val title: String, val songs: List<Song>)

private const val HOUR = 60 * 60 * 1000

/** What the start page suggests. */
class HomeModel(app: Application) : AndroidViewModel(app) {
    /** Empty until they are loaded, and without a connection. */
    val shelves get() = similar + own
    private var similar by mutableStateOf(emptyList<Shelf>()) // to the played songs
    private var own by mutableStateOf(emptyList<Shelf>()) // the rows of YouTube Music
    private var job: Job? = null
    private var loaded = 0L
    private var signedIn = false

    init {
        Played.open(app)
    }

    /** Call this whenever the start page opens. It only asks YouTube once an hour, after signing in or out, and for the first played song. */
    fun load() {
        if (Played.songs.isEmpty()) similar = emptyList() // they were cleared in the settings
        val fresh = own.isNotEmpty() && SystemClock.elapsedRealtime() - loaded < HOUR && signedIn == Account.signedIn &&
            similar.isEmpty() == Played.songs.isEmpty()
        if (fresh || job?.isActive == true) return
        signedIn = Account.signedIn
        job = viewModelScope.launch {
            val heard = Played.songs.map { it.id }.toSet()
            val rows = async { attempt { Account.home() } }
            val because = Played.songs.distinctBy { it.artist }.take(2).map { song ->
                async { attempt { listOf(Shelf("Because you played ${song.title}", Account.radio(song.id).filter { it.id !in heard }.distinctBy { it.id }.take(20))) } }
            }
            // without a connection the old ones are better than none, and the next visit tries again
            because.awaitAll().flatten().filter { it.songs.isNotEmpty() }.let { if (it.isNotEmpty()) similar = it }
            rows.await().let {
                if (it.isEmpty()) return@launch
                own = it
                loaded = SystemClock.elapsedRealtime()
            }
        }
    }

    private suspend fun attempt(ask: suspend () -> List<Shelf>) = try {
        ask()
    } catch (e: IOException) {
        Log.w("YunaPlayer", "no suggestions for the start page", e)
        emptyList()
    }
}

/** The songs that were played lately, newest first. Everything here is for the main thread. */
object Played {
    private var file: File? = null
    var songs by mutableStateOf(emptyList<Song>())
        private set

    fun open(context: Context) {
        if (file != null) return
        val file = File(context.noBackupFilesDir, "played").also { this.file = it } // stays on the phone, no copy in the cloud
        songs = try {
            if (file.exists()) JSONArray(file.readText()).toSongs() else emptyList()
        } catch (e: JSONException) {
            emptyList() // the phone went off while saving it
        }
    }

    fun add(song: Song) {
        songs = (listOf(song) + songs.filter { it.id != song.id }).take(100)
        try {
            file?.writeText(songs.toJson().toString())
        } catch (e: IOException) {
            Log.w("YunaPlayer", "the played songs are not saved", e)
        }
    }

    fun clear() {
        songs = emptyList()
        file?.delete()
    }
}
