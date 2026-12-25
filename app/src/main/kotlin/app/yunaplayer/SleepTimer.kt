package app.yunaplayer

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** When the music stops by itself. [PlaybackService] stops it and then calls [cancel]. Everything here is for the main thread. */
object SleepTimer {
    /** On the clock of [SystemClock.elapsedRealtime], or null. */
    var endsAt by mutableStateOf<Long?>(null)
        private set

    /** The music stops when the song that plays then is over. */
    var afterSong by mutableStateOf(false)
        private set

    fun start(minutes: Int) {
        afterSong = false
        endsAt = SystemClock.elapsedRealtime() + minutes * 60_000L
    }

    fun stopAfterSong() {
        endsAt = null
        afterSong = true
    }

    fun cancel() {
        endsAt = null
        afterSong = false
    }
}
