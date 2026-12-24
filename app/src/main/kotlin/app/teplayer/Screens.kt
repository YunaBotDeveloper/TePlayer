package app.teplayer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player

/** The search box, and below it the liked songs and playlists or what was found. [travel] makes a cover move to the page of its playlist. */
@Composable
fun StartPage(model: SearchModel, player: Player?, padding: PaddingValues, travel: @Composable (Int) -> Modifier, onOpen: (Int) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var settings by rememberSaveable { mutableStateOf(false) }
    // out here, so that the start screen keeps its place during a search, and no search gets the place of an earlier one
    val start = rememberLazyGridState()
    val found = rememberLazyListState()
    // An empty spot takes the focus from the search box, which hides the keyboard and the cursor. Clearing the focus instead can open
    // the keyboard again on Android 8.
    val spot = remember { FocusRequester() }
    val close: () -> Unit = {
        text = ""
        model.close()
        spot.requestFocus()
    }
    BackHandler(model.query != null, close)
    val title = when { // TalkBack says it whenever it changes
        model.query == null -> "Your music"
        model.loading -> "Loading"
        model.songs.isEmpty() -> model.message
        else -> "Search results"
    }
    Column(Modifier.semantics { paneTitle = title }) {
        // Beside the search box, not around it, or Back stops here first on Android 8 to 12. Without a size it would never get the first focus.
        Spacer(Modifier.size(1.dp).focusRequester(spot).focusTarget())
        SearchField(text, { text = it }, model.query != null, close, { settings = true }) {
            spot.requestFocus()
            found.requestScrollToItem(0)
            model.search(text)
        }
        val below = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding())
        when {
            model.query == null -> Start(player, start, below, travel, onOpen)
            model.songs.isNotEmpty() -> SongList(model.songs, player, null, found, below)
            else -> Found(model, below)
        }
    }
    if (settings) SettingsSheet { settings = false }
}

@Composable
private fun SearchField(text: String, onText: (String) -> Unit, open: Boolean, onClose: () -> Unit, onSettings: () -> Unit, onSearch: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    Box(Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets).padding(horizontal = 16.dp, vertical = 8.dp)) {
        TextField(
            text, onText,
            Modifier.fillMaxWidth().focusRequester(focus).semantics { hintText = "Search YouTube Music" },
            placeholder = { Text("Search YouTube Music", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = {
                if (open) IconButton(onClose) { Icon(painterResource(R.drawable.back), "Close the search") } else Icon(painterResource(R.drawable.search), null)
            },
            trailingIcon = {
                if (text.isNotEmpty()) {
                    IconButton({
                        onText("")
                        focus.requestFocus()
                        keyboard?.show()
                    }) { Icon(painterResource(R.drawable.close), "Clear") }
                } else if (!open) IconButton(onSettings) { Icon(painterResource(R.drawable.settings), "Settings") }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions { if (text.isNotBlank()) onSearch() },
            singleLine = true,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Found(model: SearchModel, padding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(padding), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        if (model.loading) LoadingIndicator(Modifier.size(72.dp).semantics { contentDescription = "Loading" })
        else {
            // with the weight the message is measured first: large text on a phone on its side leaves little room for this sign
            Box(Modifier.weight(1f, false).size(96.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialShapes.Cookie9Sided.toShape()), Alignment.Center) {
                Icon(painterResource(R.drawable.search), null, Modifier.size(40.dp), MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Text(model.message, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun Start(player: Player?, state: LazyGridState, padding: PaddingValues, travel: @Composable (Int) -> Modifier, onOpen: (Int) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    val playlists = Library.playlists.drop(1)
    LazyVerticalGrid(
        GridCells.Adaptive(152.dp),
        state = state,
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Liked(Library.playlists.first(), player, travel(Library.LIKED)) { onOpen(Library.LIKED) } }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Playlists", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLargeEmphasized)
                FilledTonalButton({ adding = true }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                    Icon(painterResource(R.drawable.add), null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text("Add")
                }
            }
        }
        if (playlists.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Make your own, or copy one from YouTube Music with its link", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(playlists, { it.id }) { playlist ->
            Surface({ onOpen(playlist.id) }, Modifier.animateItem(), shape = MaterialTheme.shapes.extraLarge, color = Color.Transparent) {
                Column {
                    PlaylistCover(playlist, Modifier.fillMaxWidth().aspectRatio(1f).then(travel(playlist.id)))
                    Column(Modifier.padding(8.dp)) {
                        Text(playlist.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(count(playlist.songs), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
    if (adding) AddDialog({ adding = false }, onOpen)
}

/** A tap opens the liked songs, and the button plays them. */
@Composable
private fun Liked(liked: Playlist, player: Player?, travel: Modifier, onOpen: () -> Unit) {
    val any = liked.songs.isNotEmpty()
    Surface(onOpen, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
        val words = @Composable {
            Column {
                Text(liked.name, style = MaterialTheme.typography.headlineMediumEmphasized)
                Text(if (any) count(liked.songs) else "The songs you like appear here", style = MaterialTheme.typography.bodyLarge)
            }
        }
        val play = @Composable {
            if (any) {
                FilledIconButton(
                    { player?.playSongs(liked.songs, 0) },
                    IconButtonShapes(CircleShape, IconButtonDefaults.mediumPressedShape),
                    Modifier.size(IconButtonDefaults.mediumContainerSize()),
                ) { Icon(painterResource(R.drawable.play), "Play liked songs", Modifier.size(28.dp)) }
            }
        }
        if (largeText()) {
            Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    HeartCover(liked.songs, Modifier.size(112.dp).then(travel))
                    play()
                }
                words()
            }
        } else {
            Row(Modifier.padding(20.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.SpaceBetween) {
                    words()
                    play()
                }
                HeartCover(liked.songs, Modifier.size(144.dp).then(travel))
            }
        }
    }
}

/** The cover of the newest liked song that has one, cut into a heart. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeartCover(songs: List<Song>, modifier: Modifier) {
    val heart = MaterialShapes.Heart.toShape()
    val cover = songs.firstOrNull { it.cover.isNotEmpty() }?.cover
    if (cover == null) Box(modifier.background(MaterialTheme.colorScheme.primary, heart)) else Cover(cover, heart, modifier, large = true)
}

/** The covers of the first four songs that have different ones, or a single one. */
@Composable
private fun PlaylistCover(playlist: Playlist, modifier: Modifier) {
    val covers = playlist.songs.asSequence().map { it.cover }.filter { it.isNotEmpty() }.distinct().take(4).toList()
    if (covers.size < 4) return Cover(covers.firstOrNull().orEmpty(), MaterialTheme.shapes.extraLarge, modifier, large = true)
    Column(modifier.clip(MaterialTheme.shapes.extraLarge)) {
        covers.chunked(2).forEach { Row(Modifier.weight(1f)) { it.forEach { Cover(it, RectangleShape, Modifier.weight(1f).fillMaxHeight()) } } }
    }
}

private fun count(songs: List<Song>) = if (songs.size == 1) "1 song" else "%,d songs".format(songs.size)

private fun length(songs: List<Song>): String {
    val minutes = songs.sumOf { it.seconds } / 60
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}

@Composable
fun PlaylistPage(playlist: Playlist, player: Player?, padding: PaddingValues, travel: Modifier, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val list = rememberLazyListState()
    val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val own = playlist.id != Library.LIKED
    Column(Modifier.semantics { paneTitle = playlist.name }) {
        TopAppBar(
            title = { AnimatedVisibility(scrolled, enter = fadeIn(), exit = fadeOut()) { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            navigationIcon = { IconButton(onClose) { Icon(painterResource(R.drawable.back), "Back") } },
            actions = {
                if (own) {
                    IconButton({ renaming = true }) { Icon(painterResource(R.drawable.edit), "Rename") }
                    IconButton({ deleting = true }) { Icon(painterResource(R.drawable.delete), "Delete") }
                }
            },
        )
        SongList(playlist.songs, player, playlist.id, list, PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding())) {
            PlaylistHeader(playlist, player, travel)
        }
    }
    if (renaming) PlaylistDialog("Rename playlist", { "Rename" }, playlist.name, onClose = { renaming = false }) { Library.rename(playlist.id, it) }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete this playlist?") },
            text = { Text("“${playlist.name}” will be gone for good. Songs you liked stay in your liked songs.") },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton({
                    onClose()
                    Library.delete(playlist.id)
                }) { Text("Delete") }
            },
        )
    }
}

@Composable
private fun PlaylistHeader(playlist: Playlist, player: Player?, travel: Modifier) {
    val liked = playlist.id == Library.LIKED
    val picture = @Composable {
        val size = Modifier.size(136.dp).then(travel)
        if (liked) HeartCover(playlist.songs, size) else PlaylistCover(playlist, size)
    }
    val words = @Composable {
        Column {
            Text(playlist.name, Modifier.semantics { heading() }, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmallEmphasized)
            if (playlist.songs.isNotEmpty()) {
                Text(
                    "${count(playlist.songs)} • ${length(playlist.songs)}",
                    Modifier.padding(vertical = 4.dp),
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                val height = ButtonDefaults.MediumContainerHeight
                Button({ player?.playSongs(playlist.songs, 0) }, ButtonDefaults.shapesFor(height), Modifier.padding(top = 4.dp), contentPadding = ButtonDefaults.contentPaddingFor(height, true)) {
                    Icon(painterResource(R.drawable.play), null, Modifier.size(ButtonDefaults.iconSizeFor(height)))
                    Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(height)))
                    Text("Play", style = ButtonDefaults.textStyleFor(height))
                }
            }
        }
    }
    Column(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
        if (largeText()) {
            picture()
            words()
        } else {
            Row(Modifier, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                picture()
                words()
            }
        }
        if (playlist.songs.isEmpty()) {
            Text(
                if (liked) "Tap the heart while a song plays, and it appears here" else "Search for a song, tap the three dots beside it and tick this playlist",
                Modifier.padding(top = 8.dp),
                MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
