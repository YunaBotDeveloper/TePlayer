package app.teplayer

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class SearchModel(private val saved: SavedStateHandle) : ViewModel() {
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

    init {
        saved.get<String>("query")?.let(::search) // Android closed the app in the background, bring the songs back
    }

    fun search(query: String) {
        open(query)
        job = viewModelScope.launch {
            loading = true
            val found = runCatching { online { YouTube.search(query) } }
            ensureActive() // a newer search may have replaced this one
            loading = false
            songs = found.getOrDefault(emptyList())
            message = found.exceptionOrNull()?.let {
                Log.w("TePlayer", "search failed", it)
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
