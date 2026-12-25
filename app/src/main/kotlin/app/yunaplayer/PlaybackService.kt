package app.yunaplayer

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.runtime.snapshotFlow
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Plays the queue while the app is closed. Media3 adds the notification and lock-screen controls. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var session: MediaSession
    private val scope = MainScope()
    private var last: String? = null // the playing song, if no other one follows it
    private var radio: Job? = null
    private var heard: String? = null // the song that is playing right now
    private var hearing: Job? = null

    override fun onCreate() {
        super.onCreate()
        Account.open(this)
        Played.open(this)
        // a notification left by an earlier run has a Play button that does nothing, its queue is gone
        getSystemService(NotificationManager::class.java).cancelAll()
        val http = DefaultHttpDataSource.Factory().setUserAgent(YouTube.USER_AGENT)
        val songs = DataSource.Factory { SongSource(http.createDataSource()) }
        val player = ExoPlayer.Builder(this)
            // each retry gets a new link and resumes at the same byte; the default of 3 is too few when a quarter are refused
            .setMediaSourceFactory(DefaultMediaSourceFactory(songs).setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6)))
            .setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // finding a song takes about a second, with the start of the next one already here Next does not wait for that
        player.preloadConfiguration = ExoPlayer.PreloadConfiguration(10 * C.MICROS_PER_SECOND)
        player.setShuffleOrder(FullShuffle())
        Queue.player = player
        player.addListener(object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled) player.setShuffleOrder(FullShuffle().cloneAndSet(player.mediaItemCount, player.currentMediaItemIndex))
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) = Queue.refresh(player)

            override fun onPlayerError(error: PlaybackException) {
                // Premium sound that stops working must not stop the music, it goes on from here in the quality for guests
                if (Account.giveUp(player.currentMediaItem?.mediaId.orEmpty())) return player.prepare()
                // one song that can't be played must not stop the queue; after any other error the player is paused,
                // or the first press on Play in the notification would only do that
                val reason = error.cause as? FileNotFoundException ?: return player.pause()
                Toast.makeText(this@PlaybackService, "Skipped: ${reason.message}", Toast.LENGTH_LONG).show()
                if (player.hasNextMediaItem()) {
                    player.removeMediaItem(player.currentMediaItemIndex) // or Previous would only come back here
                    player.prepare()
                }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                // an error stops the player, and changing the song does not start it again
                if (reason == Player.DISCONTINUITY_REASON_SEEK && player.playerError != null) {
                    player.prepare()
                    player.play()
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                val stopped = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
                // ran out while the music was paused and the phone asleep: it must not stop the music that starts now
                val late = playWhenReady && SleepTimer.endsAt.let { it != null && it <= SystemClock.elapsedRealtime() }
                if (stopped || late) SleepTimer.cancel()
            }

            override fun onEvents(player: Player, events: Player.Events) {
                playOn(player)
                remember(player)
            }
        })
        scope.launch { snapshotFlow { SleepTimer.afterSong }.collect { player.pauseAtEndOfMediaItems = it } }
        scope.launch {
            snapshotFlow { SleepTimer.endsAt }.collectLatest { end ->
                if (end == null) return@collectLatest
                // in short steps, a long delay does not count the time the phone sleeps
                while (SystemClock.elapsedRealtime() < end) delay((end - SystemClock.elapsedRealtime()).coerceIn(1, 1000))
                player.pause()
                SleepTimer.cancel()
            }
        }
        Discord.follow(this, player)
        session = MediaSession.Builder(this, player)
            .setSessionActivity(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            .build()
    }

    /** While the last song of the queue plays, adds similar ones, so that the music never ends. */
    private fun playOn(player: Player) {
        val song = player.currentMediaItem?.mediaId
            ?.takeIf { player.playWhenReady && player.playbackState != Player.STATE_ENDED && !player.hasNextMediaItem() }
        if (song == last) return
        last = song
        radio?.cancel()
        radio = scope.launch {
            while (song != null) {
                try {
                    return@launch Queue.addSimilar(Account.radio(song))
                } catch (e: IOException) {
                    Log.w("YunaPlayer", "no songs to go on with after $song", e)
                    delay(30_000) // the connection may be back before the song ends
                }
            }
        }
    }

    /** Keeps songs that play for half a minute, for the suggestions on the start page. Skipped ones say nothing about the user's taste. */
    private fun remember(player: Player) {
        val song = player.currentMediaItem?.takeIf { player.isPlaying }
        if (song?.mediaId == heard) return
        heard = song?.mediaId
        hearing?.cancel()
        if (song != null) hearing = scope.launch {
            delay(30_000)
            Played.add(song.toSong())
        }
    }

    /** Not for a media button that starts the app: with no queue to play, Android would kill it for not showing a notification. */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) =
        session.takeUnless { controllerInfo.connectionHints.containsKey(CONNECTION_HINT_KEY_CONTROLLER_INFO_TYPE) }

    /** Closing the app stops a paused song. The default also stops one that is loading or interrupted by a call. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!isPlaybackOngoing || Util.shouldShowPlayButton(session.player, false)) pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        SleepTimer.cancel()
        Queue.player = null
        session.player.release()
        session.release()
        super.onDestroy()
    }
}

/**
 * Reads a song, given its YouTube Music page. Every opening looks up a new link to the audio. YouTube slows one long
 * download to about twice playback speed, but not short ones, so this asks for 512 KB at a time.
 */
@OptIn(UnstableApi::class)
private class SongSource(private val http: DataSource) : DataSource by http {
    private lateinit var audio: DataSpec
    private var format: Int? = null // the one this song began in, null in the quality for guests
    private var total = 0L
    private var done = 0L
    private var failure: IOException? = null

    override fun open(dataSpec: DataSpec): Long {
        done = 0
        failure = null
        try {
            val page = dataSpec.uri
            val song = page.getQueryParameter("v").orEmpty()
            val premium = if (dataSpec.position == 0L) Account.audio(song) else format?.let { Account.audio(song, it) }
            format = premium?.first
            audio = dataSpec.withUri((premium?.second ?: YouTube.audioUrl(page.toString())).toUri())
            val size = audio.uri.getQueryParameter("clen")?.toLong() ?: throw IOException("audio link has no length")
            total = size - dataSpec.position
            openPiece()
            return total
        } catch (e: IOException) {
            // when opening fails after a seek, Media3 retries at the old position, so fail in read() instead
            // https://github.com/androidx/media/issues/3440, fixed in Media3 1.12
            failure = e
            return C.LENGTH_UNSET.toLong()
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        failure?.let { throw it }
        var count = http.read(buffer, offset, length)
        if (count == C.RESULT_END_OF_INPUT && done < total) {
            http.close()
            openPiece()
            count = http.read(buffer, offset, length)
        }
        if (count > 0) done += count
        return count
    }

    private fun openPiece() = http.open(audio.subrange(done, minOf(512 * 1024, total - done)))
}

/**
 * Plays every song: the one that starts comes first, and added ones come after all others. Media3's own order puts both
 * anywhere, and never plays what is in front of the current song.
 */
@OptIn(UnstableApi::class)
internal class FullShuffle(private val order: List<Int> = emptyList()) :
    ShuffleOrder by ShuffleOrder.DefaultShuffleOrder(order.toIntArray(), Random.nextLong()) {
    override fun cloneAndSet(insertionCount: Int, startIndex: Int) =
        FullShuffle((0 until insertionCount).shuffled().sortedByDescending { it == startIndex })

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int) = FullShuffle(
        order.map { if (it >= insertionIndex) it + insertionCount else it } + (insertionIndex until insertionIndex + insertionCount).shuffled()
    )

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int) = FullShuffle(
        order.filter { it !in indexFrom until indexToExclusive }.map { if (it >= indexToExclusive) it - (indexToExclusive - indexFrom) else it }
    )

    override fun cloneAndClear() = FullShuffle()
}
