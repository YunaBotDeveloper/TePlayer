package app.yunaplayer

import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/** Changes the songs that are lined up. No song is in there twice, one that is added again moves. Everything here is for the main thread. */
@OptIn(UnstableApi::class)
object Queue {
    private object Similar // marks the songs that were added by themselves

    /** The ids of songs that nobody asked for, they keep the music going. */
    var similar by mutableStateOf(emptySet<String>())
        private set

    /** The one of [PlaybackService], while that runs. */
    internal var player: ExoPlayer? = null

    /** Plays the song after the current one. */
    fun playNext(song: Song) = insert(song) { it.currentMediaItem?.mediaId }

    /** Plays the song after everything the user chose, but before the similar songs that keep the music going. */
    fun add(song: Song) = insert(song) { player ->
        val order = player.order()
        val chosen = order.drop(order.indexOf(player.currentMediaItemIndex) + 1).lastOrNull { !player.getMediaItemAt(it).isSimilar() }
        player.getMediaItemAt(chosen ?: player.currentMediaItemIndex).mediaId
    }

    /** Does nothing for the song that plays. Call the result to put the song back where it was. */
    fun remove(id: String): () -> Unit {
        val player = player ?: return {}
        val place = player.find(id)?.takeIf { it != player.currentMediaItemIndex } ?: return {}
        val song = player.getMediaItemAt(place)
        val order = player.order()
        val before = order.getOrNull(order.indexOf(place) - 1)?.let { player.getMediaItemAt(it).mediaId }
        player.removeMediaItem(place)
        return {
            if (this.player == player && player.mediaItemCount > 0 && player.find(id) == null) {
                player.addMediaItem(song)
                move(id, before)
            }
        }
    }

    /** Moves a song behind the one called [after], or to the start. A similar one then counts as chosen by the user. */
    fun place(id: String, after: String?) {
        val player = player ?: return
        val place = player.find(id) ?: return
        val song = player.getMediaItemAt(place)
        if (song.isSimilar()) player.replaceMediaItem(place, song.buildUpon().setTag(null).build())
        move(id, after)
    }

    private fun move(id: String, after: String?) {
        val player = player ?: return
        val from = player.find(id) ?: return
        val behind = if (after == null) null else player.find(after) ?: return
        when {
            from == behind -> return
            player.shuffleModeEnabled -> player.setShuffleOrder(FullShuffle(player.order().placed(from, behind)))
            behind == null -> player.moveMediaItem(from, 0)
            else -> player.moveMediaItem(from, if (from < behind) behind else behind + 1)
        }
    }

    /** Call this whenever the songs in the player change. */
    internal fun refresh(player: Player) {
        similar = (0 until player.mediaItemCount).map(player::getMediaItemAt).filter { it.isSimilar() }.map { it.mediaId }.toSet()
    }

    private fun MediaItem.isSimilar() = localConfiguration?.tag == Similar

    /** Lines up songs that nobody asked for, so that the music goes on. */
    internal fun addSimilar(songs: List<Song>) {
        val player = player ?: return
        val queue = player.order().map { player.getMediaItemAt(it).mediaId }
        player.addMediaItems(songs.distinctBy { it.id }.filter { it.id !in queue }.map { it.toMediaItem().buildUpon().setTag(Similar).build() })
    }

    private fun insert(song: Song, after: (ExoPlayer) -> String?) {
        val player = player ?: return
        if (player.mediaItemCount == 0) return player.playSongs(listOf(song), 0)
        if (song.id == player.currentMediaItem?.mediaId) return
        remove(song.id) // first, or it could be the one to put it behind
        val behind = after(player) ?: return
        player.addMediaItem(song.toMediaItem())
        move(song.id, behind)
    }

    private fun Player.find(id: String) = (0 until mediaItemCount).firstOrNull { getMediaItemAt(it).mediaId == id }

    /** The places of all songs, in the order they play. */
    private fun Player.order() = currentTimeline.let { songs ->
        generateSequence(songs.getFirstWindowIndex(shuffleModeEnabled)) { songs.getNextWindowIndex(it, Player.REPEAT_MODE_OFF, shuffleModeEnabled) }
            .takeWhile { it >= 0 }.toList()
    }
}

/** Moves the [item] behind another one, or to the start. */
internal fun List<Int>.placed(item: Int, behind: Int?) =
    (listOf(null) + filter { it != item }).flatMap { if (it == behind) listOf(it, item) else listOf(it) }.filterNotNull()
