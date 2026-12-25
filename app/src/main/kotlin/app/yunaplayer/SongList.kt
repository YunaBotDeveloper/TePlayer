package app.yunaplayer

import android.text.format.DateUtils
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** Songs under a [header]. A tap on one plays the list from there on, a paused one goes on. [playlist] is the one they are in, or null for search results. */
@OptIn(UnstableApi::class)
@Composable
fun SongList(
    songs: List<Song>, player: Player?, playlist: Int?, state: LazyListState, padding: PaddingValues,
    modifier: Modifier = Modifier.fillMaxSize(), header: (@Composable () -> Unit)? = null,
) {
    val playing = rememberCurrentMediaItemState(player).mediaItem?.mediaId
    val button = rememberPlayPauseButtonState(player)
    val paused = button.showPlay
    var menu by remember { mutableStateOf<Song?>(null) }
    LazyColumn(modifier, state, padding) {
        if (header != null) item(contentType = "header") { header() }
        itemsIndexed(songs, { _, song -> song.id }, { _, _ -> "song" }) { index, song ->
            val now = song.id == playing
            SongRow(song, now, paused, Modifier.animateItem(), {
                val goesOn = now && paused && player?.playbackState != Player.STATE_ENDED
                val sameQueue = player?.currentMediaItemIndex == index && player.mediaItemCount == songs.size
                if (goesOn && sameQueue) button.onClick() else player?.playSongs(songs, index, if (goesOn) player.currentPosition else 0)
            }, { menu = song })
        }
    }
    menu?.let { SongSheet(it, playlist) { menu = null } }
}

/** One song of a list. [now] is for the one that plays. At its [end] are three dots, if nothing else. */
@Composable
fun SongRow(
    song: Song, now: Boolean, paused: Boolean, modifier: Modifier, onClick: () -> Unit, onMenu: () -> Unit,
    end: @Composable () -> Unit = { IconButton(onMenu) { Icon(painterResource(R.drawable.more), "More for ${song.title}") } },
) {
    val colors = MaterialTheme.colorScheme
    ListItem(
        onClick = onClick,
        modifier = modifier.semantics { if (now) stateDescription = if (paused) "Paused" else "Playing" },
        leadingContent = {
            Box(Modifier.size(52.dp)) {
                Cover(song.cover, MaterialTheme.shapes.small, Modifier.fillMaxSize())
                if (now) {
                    Box(Modifier.fillMaxSize().background(colors.primaryContainer.copy(alpha = .8f), MaterialTheme.shapes.small), Alignment.Center) {
                        Icon(painterResource(if (paused) R.drawable.play else R.drawable.playing), null, tint = colors.onPrimaryContainer)
                    }
                }
            }
        },
        trailingContent = end,
        supportingContent = {
            val length = DateUtils.formatElapsedTime(song.seconds)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (largeText()) Text("${song.artist}\n$length")
                else { // two texts, so that a long name does not push the length out
                    Text(song.artist, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(" • $length")
                }
            }
        },
        verticalAlignment = Alignment.CenterVertically,
        onLongClick = onMenu,
        onLongClickLabel = "More",
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        contentPadding = PaddingValues(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), // the three dots bring their own space
    ) {
        // the song that plays shows in the colour of its title and the sign on its cover
        Text(song.title, color = if (now) colors.primary else Color.Unspecified, maxLines = if (largeText()) 3 else 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.run { if (now) bodyLargeEmphasized else bodyLarge })
    }
}

/** Whether the user chose text so large that things beside each other no longer fit. */
@Composable
fun largeText() = LocalDensity.current.fontScale > 1.3f

/** A picture, or a note while there is none. With [large] a sharper one appears on top of it, if there is one. */
@Composable
fun Cover(url: String, shape: Shape, modifier: Modifier, large: Boolean = false) {
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
        Icon(painterResource(R.drawable.music_note), null, Modifier.fillMaxSize(.5f), MaterialTheme.colorScheme.onSurfaceVariant)
        AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (large) AsyncImage(url.large(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** For a picture across the page: it darkens at the top for what lies on it, and melts into the page at the bottom. */
fun Modifier.melt(page: Color) = drawWithContent {
    drawContent()
    drawRect(Brush.verticalGradient(0f to page.copy(alpha = .75f), .18f to page.copy(alpha = .55f), .35f to page.copy(alpha = 0f), .45f to page.copy(alpha = 0f), 1f to page))
}

/** Everything that can be done with one song. [from] is the playlist it was opened in. [onSleep] opens the sleep timer, for the song that plays. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongSheet(song: Song, from: Int?, onSleep: (() -> Unit)? = null, onClose: () -> Unit) {
    var naming by remember { mutableStateOf(false) }
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val openArtist = LocalArtist.current
    val playing = remember { Queue.player?.currentMediaItem?.mediaId == song.id }
    fun close(then: () -> Unit = {}) {
        scope.launch { sheet.hide() }.invokeOnCompletion {
            onClose()
            then()
        }
    }
    ModalBottomSheet(onClose, sheetState = sheet) {
        val row = ListItemDefaults.colors(containerColor = Color.Transparent)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 16.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(song.cover, MaterialTheme.shapes.large, Modifier.size(72.dp))
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text(song.title, style = MaterialTheme.typography.titleMediumEmphasized)
                    Text(song.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                Heart(song)
            }
            if (onSleep != null) {
                ListItem(
                    onClick = { close(onSleep) },
                    leadingContent = { Icon(painterResource(R.drawable.bedtime), null) },
                    supportingContent = sleepText()?.let { { Text(it) } },
                    colors = row,
                ) { Text("Sleep timer") }
            }
            if (!playing) {
                ListItem(
                    onClick = {
                        Queue.playNext(song)
                        Toast.makeText(context, "Plays next", Toast.LENGTH_SHORT).show()
                        close()
                    },
                    leadingContent = { Icon(painterResource(R.drawable.playlist_play), null) },
                    colors = row,
                ) { Text("Play next") }
                ListItem(
                    onClick = {
                        Queue.add(song)
                        Toast.makeText(context, "Added to the queue", Toast.LENGTH_SHORT).show()
                        close()
                    },
                    leadingContent = { Icon(painterResource(R.drawable.queue), null) },
                    colors = row,
                ) { Text("Add to queue") }
            }
            if (song.artist.isNotBlank()) {
                ListItem(
                    onClick = { close { openArtist(song.artist) } },
                    leadingContent = { Icon(painterResource(R.drawable.person), null) },
                    colors = row,
                ) { Text("Go to artist") }
            }
            if (from != null && from != Library.LIKED) {
                ListItem(
                    onClick = {
                        Library.remove(from, song)
                        close()
                    },
                    leadingContent = { Icon(painterResource(R.drawable.playlist_remove), null) },
                    colors = row,
                ) { Text("Remove from this playlist") }
            }
            ListItem(
                onClick = { naming = true },
                leadingContent = { Icon(painterResource(R.drawable.playlist_add), null) },
                colors = row,
            ) { Text("Add to a new playlist") }
            Library.playlists.drop(1).forEach { playlist ->
                val within = playlist.songs.any { it.id == song.id }
                ListItem(
                    checked = within,
                    onCheckedChange = { if (it) Library.add(playlist.id, song) else Library.remove(playlist.id, song) },
                    leadingContent = { Checkbox(within, null) },
                    colors = row,
                ) { Text(playlist.name) }
            }
        }
    }
    if (naming) PlaylistDialog("New playlist", { "Create" }, onClose = { naming = false }) { Library.create(it, listOf(song)) }
}

@Composable
fun Heart(song: Song) {
    val liked = Library.isLiked(song)
    IconToggleButton(liked, { Library.toggleLike(song) }) {
        Icon(painterResource(if (liked) R.drawable.heart_filled else R.drawable.heart), "Like")
    }
}
