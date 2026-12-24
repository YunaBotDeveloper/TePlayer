package app.teplayer

import android.text.format.DateUtils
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberPlaylistState
import androidx.media3.ui.compose.state.rememberShuffleButtonState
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
            val colors = MaterialTheme.colorScheme
            val now = song.id == playing
            ListItem(
                onClick = {
                    val goesOn = now && paused && player?.playbackState != Player.STATE_ENDED
                    val sameQueue = player?.currentMediaItemIndex == index && player.mediaItemCount == songs.size
                    if (goesOn && sameQueue) button.onClick() else player?.playSongs(songs, index, if (goesOn) player.currentPosition else 0)
                },
                modifier = Modifier.animateItem().semantics { if (now) stateDescription = if (paused) "Paused" else "Playing" },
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
                trailingContent = { IconButton({ menu = song }) { Icon(painterResource(R.drawable.more), "More for ${song.title}") } },
                supportingContent = {
                    val length = DateUtils.formatElapsedTime(song.seconds)
                    if (largeText()) Text("${song.artist}\n$length")
                    else Row { // two texts, so that a long name does not push the length out
                        Text(song.artist, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(" • $length")
                    }
                },
                verticalAlignment = Alignment.CenterVertically,
                onLongClick = { menu = song },
                onLongClickLabel = "More",
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                contentPadding = PaddingValues(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), // the three dots bring their own space
            ) {
                // the song that plays shows in the colour of its title and the sign on its cover
                Text(song.title, color = if (now) colors.primary else Color.Unspecified, maxLines = if (largeText()) 3 else 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.run { if (now) bodyLargeEmphasized else bodyLarge })
            }
        }
    }
    menu?.let { SongSheet(it, playlist) { menu = null } }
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
    drawRect(Brush.verticalGradient(0f to page.copy(alpha = .6f), .25f to page.copy(alpha = 0f), .45f to page.copy(alpha = 0f), 1f to page))
}

/** Everything that can be done with one song. [from] is the playlist it was opened in. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongSheet(song: Song, from: Int?, onClose: () -> Unit) {
    var naming by remember { mutableStateOf(false) }
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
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
            if (from != null && from != Library.LIKED) {
                ListItem(
                    onClick = {
                        Library.remove(from, song)
                        scope.launch { sheet.hide() }.invokeOnCompletion { onClose() }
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

/** The songs that are lined up, in the order of their list. A tap plays on from there. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(player: Player, onClose: () -> Unit) {
    val queue = rememberPlaylistState(player)
    val songs = List(queue.mediaItemCount) { queue.getMediaItemAt(it).toSong() }
    ModalBottomSheet(onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Text("Queue", Modifier.padding(horizontal = 24.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized)
        Text(
            // shortcut: the list is not in shuffled order, the app can't ask the player for that order. Shuffle the list itself if that gets annoying
            if (rememberShuffleButtonState(player).shuffleOn) "Shuffle is on, so the songs play in another order" else "In the order they play",
            Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 8.dp),
            MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        SongList(songs, player, null, rememberLazyListState(queue.currentMediaItemIndex.coerceAtLeast(0)), PaddingValues(bottom = 16.dp), Modifier)
    }
}

@Composable
fun Heart(song: Song) {
    val liked = Library.isLiked(song)
    IconToggleButton(liked, { Library.toggleLike(song) }) {
        Icon(painterResource(if (liked) R.drawable.heart_filled else R.drawable.heart), "Like")
    }
}
