package app.teplayer

import android.content.ComponentName
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

/** The background player, or null until the connection to it is ready. */
@Composable
fun rememberPlayer(): Player? {
    val context = LocalContext.current.applicationContext // the connection closes after the activity is gone
    return produceState<Player?>(null) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val connection = MediaController.Builder(context, token).buildAsync()
        connection.addListener(
            { if (!connection.isCancelled) value = connection.get() },
            ContextCompat.getMainExecutor(context),
        )
        awaitDispose { MediaController.releaseFuture(connection) }
    }.value
}

/** Plays the list, starting with this one of its songs, [at] this many milliseconds into it. */
fun Player.playSongs(songs: List<Song>, start: Int, at: Long = 0) {
    setMediaItems(songs.map { it.toMediaItem() }, start, at)
    prepare()
    play()
}

private fun Song.toMediaItem() = MediaItem.Builder()
    .setMediaId(id)
    .setUri("https://music.youtube.com/watch?v=$id")
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setDurationMs(seconds * 1000)
            .setArtworkUri(cover.ifEmpty { null }?.large()?.toUri()) // the small one is too blurry for the lock screen
            .build()
    )
    .build()

fun MediaItem.toSong() = Song(
    id = mediaId,
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    seconds = (mediaMetadata.durationMs ?: 0) / 1000,
    cover = mediaMetadata.artworkUri?.toString().orEmpty().small(),
)

// Covers from a search come in any size, pictures of videos only in some.
// shortcut: 1 video in 90 has no picture this large and shows none, load the small one instead if that gets annoying
fun String.large() = replace(Regex("=w\\d+-h\\d+"), "=w544-h544").replace("/mqdefault.", "/maxresdefault.")
fun String.small() = replace(Regex("=w\\d+-h\\d+"), "=w320-h320").replace("/maxresdefault.", "/mqdefault.")
