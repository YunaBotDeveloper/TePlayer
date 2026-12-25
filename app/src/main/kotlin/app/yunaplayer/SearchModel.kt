package app.yunaplayer

import android.app.Application
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class SearchModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    /** What was searched for, or null when no results are open. */
    var query by mutableStateOf<String?>(null)
        private set
    var songs by mutableStateOf(emptyList<Song>())
        private set
    var loading by mutableStateOf(false)
        private set

    /** Why there are no songs. */
    var message by mutableStateOf("")
        private set
    private var job: Job? = null

    private val file = File(app.noBackupFilesDir, "searches") // what someone searched for stays on the phone, no copy in the cloud
    private var past by mutableStateOf(if (file.exists()) file.readLines() else emptyList())
    private var typed by mutableStateOf("")
    private var answers by mutableStateOf(emptyList<String>())
    private var typing: Job? = null

    /** Earlier searches to offer under the search box, newest first. While something is typed, only the ones it is part of. */
    val earlier get() = typed.trim().let { text -> past.filter { it.contains(text, ignoreCase = true) }.take(if (text.isEmpty()) 20 else 3) }

    /** What YouTube suggests for the typed text, without the [earlier] ones. Empty without a connection. */
    val suggestions get() = earlier.let { shown -> answers.filter { answer -> shown.none { it.equals(answer, ignoreCase = true) } } }

    init {
        saved.get<String>("query")?.let(::search) // Android closed the app in the background, bring the songs back
    }

    /** Call this whenever the text in the search box changes. */
    fun type(text: String) {
        if (text == typed) return // also after a search, whose text needs no suggestions
        typed = text
        typing?.cancel()
        if (text.isBlank()) {
            answers = emptyList()
            return
        }
        typing = viewModelScope.launch {
            delay(300) // not for every letter, YouTube blocks a network that asks too often
            answers = try {
                Account.suggestions(text.trim())
            } catch (e: IOException) {
                Log.w("YunaPlayer", "no search suggestions", e)
                emptyList()
            }
        }
    }

    /** Deletes one of the [earlier] searches. */
    fun forget(search: String) = keep(past - search)

    private fun keep(searches: List<String>) {
        past = searches
        try {
            file.writeText(searches.joinToString("\n"))
        } catch (e: IOException) {
            Log.w("YunaPlayer", "earlier searches are not saved", e) // no reason to stop the search
        }
    }

    fun search(query: String) {
        open(query)
        typing?.cancel()
        typed = query
        answers = emptyList()
        keep(past.withNewest(query))
        job = viewModelScope.launch {
            loading = true
            val found = runCatching { online { YouTube.search(query) } }
            ensureActive() // a newer search may have replaced this one
            loading = false
            songs = found.getOrDefault(emptyList())
            message = found.exceptionOrNull()?.let {
                Log.w("YunaPlayer", "search failed", it)
                "Search failed: ${it.message}"
            } ?: "No songs found"
        }
    }

    fun close() = open(null)

    private fun open(query: String?) {
        job?.cancel()
        saved["query"] = query
        this.query = query
        songs = emptyList()
        loading = false
    }
}

/** At most 50, none twice. Each is one line in the file. */
internal fun List<String>.withNewest(search: String): List<String> {
    val line = search.trim().replace(Regex("\\s+"), " ")
    return (listOf(line) + filter { !it.equals(line, ignoreCase = true) }).filter { it.isNotEmpty() }.take(50)
}

/** One song of each artist, those with the most songs first. */
internal fun favourites(songs: List<Song>): List<Song> = songs.filter { it.artist.isNotBlank() }.groupBy { it.artist }.values
    .sortedByDescending { it.size }.take(12).map { all -> all.firstOrNull { it.cover.isNotEmpty() } ?: all.first() }
