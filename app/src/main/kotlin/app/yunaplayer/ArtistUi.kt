package app.yunaplayer

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player

/** Pages that lie on top of the tabs and playlists. */
sealed interface Page {
    data class OfArtist(val name: String) : Page
    data class OfAlbum(val album: Album) : Page
}

/** Opens the page for the artist of a song, from anywhere. */
val LocalArtist = staticCompositionLocalOf<(String) -> Unit> { {} }

/** The page of an artist. For a song of several, [names] has all of them, and the page asks which one. */
@Composable
fun ArtistPage(names: String, player: Player?, padding: PaddingValues, onAlbum: (Album) -> Unit, onClose: () -> Unit) {
    val list = rememberLazyListState()
    val below = PaddingValues(bottom = padding.calculateBottomPadding())
    PicturePage(names, list, onClose) {
        Loaded(names, Modifier.fillMaxSize().padding(below), {
            val all = Account.artists(names)
            all to if (all.size == 1) Account.artist(all.single()) else null
        }) { (all, artist) ->
            when {
                artist != null -> SongList(artist.songs, player, null, list, below) {
                    Column {
                        ListHeader(artist.name, "", artist.picture, artist.songs, player, large = false)
                        AlbumRow("Albums", artist.albums, onAlbum)
                        AlbumRow("Singles and EPs", artist.singles, onAlbum)
                        if (artist.songs.isNotEmpty()) RowTitle("Most played songs")
                    }
                }
                else -> Column {
                    ListHeader(if (all.size > 1) "Which artist?" else names, if (all.size > 1) "" else "YouTube Music has no page for this artist", "", emptyList(), player)
                    val open = LocalArtist.current
                    if (all.size > 1) all.forEach { name ->
                        ListItem({ open(name) }, leadingContent = { Icon(painterResource(R.drawable.person), null) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent)) { Text(name) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowTitle(title: String) =
    Text(title, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLargeEmphasized)

@Composable
private fun AlbumRow(title: String, albums: List<Album>, onAlbum: (Album) -> Unit) {
    if (albums.isEmpty()) return
    RowTitle(title)
    val card = MaterialTheme.shapes.large.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize) // round corners there would cut into the text
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums) { album ->
            Column(Modifier.width(136.dp).clip(card).clickable { onAlbum(album) }) {
                Cover(album.cover, MaterialTheme.shapes.large, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(album.title, Modifier.padding(top = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(album.about, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** The songs of an album, which can be kept as a playlist. */
@Composable
fun AlbumPage(album: Album, player: Player?, padding: PaddingValues, onClose: () -> Unit) {
    val list = rememberLazyListState()
    val below = PaddingValues(bottom = padding.calculateBottomPadding())
    val context = LocalContext.current
    val openArtist = LocalArtist.current
    var songs by remember { mutableStateOf(emptyList<Song>()) }
    val kept = Library.playlists.any { it.name == album.title && it.songs.map(Song::id) == songs.map(Song::id) }
    PicturePage(album.title, list, onClose, {
        if (album.artist.isNotEmpty()) BarButton(R.drawable.person, "Go to artist") { openArtist(album.artist) }
        BarButton(R.drawable.playlist_add, if (kept) "In your playlists" else "Add to your playlists", songs.isNotEmpty() && !kept) {
            Library.create(album.title, songs)
            Toast.makeText(context, "Added to your playlists", Toast.LENGTH_SHORT).show()
        }
    }) {
        Loaded(album, Modifier.fillMaxSize().padding(below), { Account.album(album).also { songs = it } }) {
            SongList(it, player, null, list, below) {
                val about = listOf(album.artist, album.about, count(it), length(it)).filter(String::isNotEmpty).joinToString(" • ")
                ListHeader(album.title, about, album.cover, it, player)
            }
        }
    }
}
