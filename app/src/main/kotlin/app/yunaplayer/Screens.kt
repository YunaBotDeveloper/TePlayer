package app.yunaplayer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items as rows
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.Player
import java.io.IOException
import java.util.Calendar

/** The pages that the bar at the bottom leads to. */
enum class Tab(val label: String, val icon: Int, val chosen: Int) {
    HOME("Home", R.drawable.home, R.drawable.home_filled),
    SEARCH("Search", R.drawable.search, R.drawable.search),
    LIBRARY("Library", R.drawable.library, R.drawable.library_filled),
    SETTINGS("Settings", R.drawable.settings, R.drawable.settings_filled),
}

/** The name of a page. */
@Composable
fun PageTitle(title: String) = Text(
    title, Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets).padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 12.dp).semantics { heading() },
    maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineMediumEmphasized,
)

/** The height of the picture at the top of a page. On a low window it leaves room for the rest. */
@Composable
private fun topHeight() = (LocalWindowInfo.current.containerDpSize.height * .45f).coerceIn(200.dp, 400.dp)

/** A cover across the top of a page, under the status bar, with [content] on it. */
@Composable
private fun TopPicture(cover: String, modifier: Modifier, large: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().height(topHeight())) {
        Cover(cover, RectangleShape, modifier.fillMaxSize().melt(MaterialTheme.colorScheme.surface), large)
        content()
    }
}

/** Something to play right away: the liked songs, the playlists, the songs played lately, and what YouTube suggests. [travel] makes a cover move to the page of its playlist. */
@Composable
fun HomePage(home: HomeModel, player: Player?, padding: PaddingValues, travel: @Composable (Int) -> Modifier, onSearch: () -> Unit, onOpen: (Int) -> Unit) {
    val lists = Library.playlists.filter { it.id != Library.LIKED || it.songs.isNotEmpty() }
    val greeting = when (remember { Calendar.getInstance()[Calendar.HOUR_OF_DAY] }) {
        in 5..11 -> "Good morning"
        in 12..17 -> "Good afternoon"
        else -> "Good evening"
    }
    // the picture across the top: the first list that has one
    val top = lists.firstOrNull { list -> list.songs.any { it.cover.isNotEmpty() } }
    val tiles = lists.filter { it.id != top?.id }.take(6)
    // a card is round where its cover is: a round corner at the bottom would cut into the first letter of the text there
    val card = MaterialTheme.shapes.large.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize)
    var menu by remember { mutableStateOf<Song?>(null) }
    // also when the app comes back after hours in the background
    LifecycleResumeEffect(Account.signedIn) {
        home.load()
        onPauseOrDispose {}
    }
    Column(Modifier.semantics { paneTitle = "Home" }) {
        if (top == null) PageTitle(greeting)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = padding.calculateBottomPadding()), Arrangement.spacedBy(8.dp)) {
            if (lists.isEmpty()) {
                // at the top and not in the middle: the suggestions arrive a moment later, and the button must not jump then
                Text("Like a song or make a playlist, and it shows up here", Modifier.padding(horizontal = 16.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onSearch, Modifier.padding(horizontal = 16.dp)) { Text("Find a song") }
            }
            if (top != null) {
                TopPicture(top.songs.first { it.cover.isNotEmpty() }.cover, travel(top.id)) {
                    // the page's colour behind the words, or a busy cover makes them hard to read
                    val page = MaterialTheme.colorScheme.surface
                    Column(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth()
                            .background(Brush.verticalGradient(0f to page.copy(alpha = 0f), .35f to page.copy(alpha = .7f), 1f to page))
                            .padding(start = 16.dp, end = 16.dp, top = 48.dp),
                    ) {
                        Text(greeting, style = MaterialTheme.typography.titleMedium)
                        Text(top.name, Modifier.semantics { heading() }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineLargeEmphasized)
                        Text(count(top.songs), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                            Button({ player?.playSongs(top.songs, 0) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                                Icon(painterResource(R.drawable.play), null, Modifier.size(ButtonDefaults.IconSize))
                                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                Text("Play")
                            }
                            FilledTonalButton({ onOpen(top.id) }) { Text("View") }
                        }
                    }
                }
            }
            if (tiles.isNotEmpty()) Text("Your playlists", Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleLargeEmphasized)
            if (tiles.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rows(tiles, { it.id }) { playlist ->
                    Surface({ onOpen(playlist.id) }, Modifier.width(136.dp).animateItem(), shape = card, color = Color.Transparent) {
                        Column {
                            val square = Modifier.fillMaxWidth().aspectRatio(1f)
                            if (playlist.id == Library.LIKED) {
                                Box(square.background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.large), Alignment.Center) {
                                    HeartCover(playlist.songs, Modifier.fillMaxSize(.6f).then(travel(playlist.id)))
                                }
                            } else PlaylistCover(playlist, square.then(travel(playlist.id)), MaterialTheme.shapes.large)
                            Text(playlist.name, Modifier.padding(top = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text(count(playlist.songs), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            // the suggestions come last: they arrive a moment after the page, and nothing above them moves then
            // each row with the list that a tap on it plays
            val shelves = (if (Played.songs.isEmpty()) emptyList() else listOf(Shelf("Played lately", Played.songs.take(10)) to Played.songs)) + home.shelves.map { it to it.songs }
            shelves.forEach { (shelf, queue) ->
                Text(
                    shelf.title, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).semantics { heading() },
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLargeEmphasized,
                )
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(shelf.songs, { _, song -> song.id }) { index, song ->
                        Column(
                            Modifier.width(136.dp).animateItem().clip(card).combinedClickable(
                                onLongClickLabel = "More", // the way to like a suggested song or to put it into a playlist
                                onLongClick = { menu = song },
                            ) { player?.playSongs(queue, index) },
                        ) {
                            Cover(song.cover, MaterialTheme.shapes.large, Modifier.fillMaxWidth().aspectRatio(1f))
                            Text(song.title, Modifier.padding(top = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text(song.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    menu?.let { SongSheet(it, null) { menu = null } }
}

/** The search box, and below it what was found. */
@Composable
fun SearchPage(model: SearchModel, player: Player?, padding: PaddingValues) {
    var text by rememberSaveable { mutableStateOf("") }
    val found = rememberLazyListState() // out here, so that no search gets the place of an earlier one
    // An empty spot takes the focus from the search box, which hides the keyboard and the cursor. Clearing the focus instead can open
    // the keyboard again on Android 8.
    val spot = remember { FocusRequester() }
    val close: () -> Unit = {
        text = ""
        model.close()
        spot.requestFocus()
    }
    BackHandler(model.query != null, close)
    LaunchedEffect(text) { model.type(text) }
    val search: (String) -> Unit = {
        text = it
        spot.requestFocus()
        found.requestScrollToItem(0)
        model.search(it)
    }
    val earlier = model.earlier
    val suggestions = model.suggestions
    val openArtist = LocalArtist.current
    val artists = remember(Library.playlists, Played.songs) { favourites(Played.songs + Library.playlists.flatMap { it.songs }) }
    val title = when { // TalkBack says it whenever it changes
        model.query == null -> "Search"
        model.loading -> "Loading"
        model.songs.isEmpty() -> model.message
        else -> "Search results"
    }
    Column(Modifier.semantics { paneTitle = title }) {
        // Beside the search box, not around it, or Back stops here first on Android 8 to 12. Without a size it would never get the first focus.
        Spacer(Modifier.size(1.dp).focusRequester(spot).focusTarget())
        SearchField(text, { text = it }, model.query != null, close) { search(text) }
        val below = PaddingValues(bottom = padding.calculateBottomPadding())
        val sign = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding())
        when {
            // what could be searched for, until a search is made and again once its text is changed
            text != model.query && (earlier.isNotEmpty() || suggestions.isNotEmpty() || (text.isBlank() && artists.isNotEmpty())) -> {
                // shortcut: on Android 8 to 10 the keyboard's space can stay after it is gone, the list then only scrolls in the upper part
                LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = below) {
                    if (text.isBlank() && artists.isNotEmpty()) {
                        item { Above("Your artists") }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                                rows(artists, { it.artist }) { Artist(it) { openArtist(it.artist) } }
                            }
                        }
                    }
                    if (text.isBlank() && earlier.isNotEmpty()) item { Above("Recent searches") }
                    rows(earlier, { "earlier $it" }) {
                        Hint(it, R.drawable.history, Modifier.animateItem(), { search(it) }) {
                            IconButton({ model.forget(it) }) { Icon(painterResource(R.drawable.close), "Remove $it from your searches") }
                        }
                    }
                    rows(suggestions, { "suggestion $it" }) { Hint(it, R.drawable.search, Modifier.animateItem(), { search(it) }) }
                }
            }
            model.songs.isNotEmpty() -> SongList(model.songs, player, null, found, below)
            model.loading -> Sign(null, sign)
            else -> Sign(if (model.query == null) "Find songs on YouTube Music" else model.message, sign)
        }
    }
}

/** The name of a part of the search page. */
@Composable
private fun Above(title: String) = Text(
    title, Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp).semantics { heading() },
    MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall,
)

/** The artist of a [song], with its cover for a face. */
@Composable
private fun Artist(song: Song, onClick: () -> Unit) = Column(
    Modifier.width(104.dp).clip(MaterialTheme.shapes.large).clickable(onClick = onClick).padding(8.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
) {
    Cover(song.cover, CircleShape, Modifier.size(88.dp))
    Text(song.artist, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
}

/** A search to tap instead of typing it. */
@Composable
private fun Hint(text: String, icon: Int, modifier: Modifier, onClick: () -> Unit, end: (@Composable () -> Unit)? = null) = ListItem(
    onClick = onClick,
    modifier = modifier,
    leadingContent = { Icon(painterResource(icon), null) },
    trailingContent = end,
    verticalAlignment = Alignment.CenterVertically,
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    contentPadding = PaddingValues(start = 20.dp, end = if (end == null) 16.dp else 4.dp, top = 4.dp, bottom = 4.dp),
) { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) }

@Composable
private fun SearchField(text: String, onText: (String) -> Unit, open: Boolean, onClose: () -> Unit, onSearch: () -> Unit) {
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
                }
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

/** What a page says while it has nothing to list, with room for a button. Without a [message] it is loading. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Sign(message: String?, padding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(padding), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        if (message == null) LoadingIndicator(Modifier.size(72.dp).semantics { contentDescription = "Loading" })
        else {
            // with the weight the message is measured first: large text on a phone on its side leaves little room for this sign
            Box(Modifier.weight(1f, false).size(96.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialShapes.Cookie9Sided.toShape()), Alignment.Center) {
                Icon(painterResource(R.drawable.search), null, Modifier.size(40.dp), MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Text(message, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** The liked songs and all playlists, and the place to add one. */
@Composable
fun LibraryPage(player: Player?, padding: PaddingValues, travel: @Composable (Int) -> Modifier, onOpen: (Int) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    val playlists = Library.playlists.drop(1)
    Column(Modifier.semantics { paneTitle = "Library" }) {
        PageTitle("Library")
        LazyVerticalGrid(
            GridCells.Adaptive(152.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding()),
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
private fun PlaylistCover(playlist: Playlist, modifier: Modifier, shape: Shape = MaterialTheme.shapes.extraLarge) {
    val covers = playlist.songs.asSequence().map { it.cover }.filter { it.isNotEmpty() }.distinct().take(4).toList()
    if (covers.size < 4) return Cover(covers.firstOrNull().orEmpty(), shape, modifier, large = true)
    Column(modifier.clip(shape)) {
        covers.chunked(2).forEach { Row(Modifier.weight(1f)) { it.forEach { Cover(it, RectangleShape, Modifier.weight(1f).fillMaxHeight()) } } }
    }
}

internal fun count(songs: List<Song>) = if (songs.size == 1) "1 song" else "%,d songs".format(songs.size)

internal fun length(songs: List<Song>): String {
    val minutes = songs.sumOf { it.seconds } / 60
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}

@Composable
fun PlaylistPage(playlist: Playlist, player: Player?, padding: PaddingValues, travel: Modifier, onClose: () -> Unit) {
    val list = rememberLazyListState()
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    PicturePage(playlist.name, list, onClose, {
        if (playlist.id != Library.LIKED) {
            BarButton(R.drawable.edit, "Rename") { renaming = true }
            BarButton(R.drawable.delete, "Delete") { deleting = true }
        }
    }) {
        SongList(playlist.songs, player, playlist.id, list, PaddingValues(bottom = padding.calculateBottomPadding())) {
            val songs = playlist.songs
            ListHeader(playlist.name, if (songs.isEmpty()) "" else "${count(songs)} • ${length(songs)}", songs.firstOrNull { it.cover.isNotEmpty() }?.cover.orEmpty(), songs, player, travel) {
                if (songs.isEmpty()) {
                    Text(
                        if (playlist.id == Library.LIKED) "Tap the heart while a song plays, and it appears here" else "Search for a song, tap the three dots beside it and tick this playlist",
                        Modifier.padding(top = 8.dp),
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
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

/** A page whose picture lies under the bar at the top. The bar only gets a colour and the [title] once the [list] has moved on. Use [BarButton] for the [actions]. */
@Composable
fun PicturePage(title: String, list: LazyListState, onClose: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable () -> Unit) {
    BackHandler(onBack = onClose)
    val picture = with(LocalDensity.current) { (topHeight() - 64.dp).toPx() }
    val scrolled by remember(list, picture) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > picture } }
    val bar by animateColorAsState(MaterialTheme.colorScheme.surface.copy(alpha = if (scrolled) 1f else 0f), MaterialTheme.motionScheme.fastEffectsSpec())
    Box(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        content()
        TopAppBar(
            title = { AnimatedVisibility(scrolled, enter = fadeIn(), exit = fadeOut()) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            navigationIcon = { BarButton(R.drawable.back, "Back", onClick = onClose) },
            actions = actions,
            colors = TopAppBarDefaults.topAppBarColors(containerColor = bar),
        )
    }
}

/** A button on a picture, which could swallow it without the disc. */
@Composable
fun BarButton(icon: Int, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    IconButton(
        onClick, Modifier.padding(horizontal = 4.dp), enabled,
        colors = IconButtonDefaults.iconButtonColors(colors.surface.copy(alpha = .5f), colors.onSurface, colors.surface.copy(alpha = .5f)),
    ) { Icon(painterResource(icon), text) }
}

/** The cover across the top, below it the name and the ways to start, and then [more]. Without [large] the cover is taken as it is. */
@Composable
fun ListHeader(
    name: String, about: String, cover: String, songs: List<Song>, player: Player?,
    travel: Modifier = Modifier, large: Boolean = true, more: @Composable ColumnScope.() -> Unit = {},
) = Column {
    // without a picture the name starts below the bar
    if (cover.isEmpty()) Spacer(Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets).height(TopAppBarDefaults.TopAppBarExpandedHeight))
    else TopPicture(cover, travel, large) {}
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Text(
            name, Modifier.semantics { heading() },
            textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineMediumEmphasized,
        )
        if (about.isNotEmpty()) Text(about, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        if (songs.isNotEmpty()) {
            // large text puts the second button below the first
            FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp)) {
                StartButton("Shuffle", R.drawable.shuffle, false) {
                    player?.shuffleModeEnabled = true
                    player?.playSongs(songs, songs.indices.random())
                }
                StartButton("Play", R.drawable.play, true) { player?.playSongs(songs, 0) }
            }
        }
        more()
    }
}

/** What [load] brings, or a sign while it does or why it failed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> Loaded(key: Any, modifier: Modifier, load: suspend () -> T, content: @Composable (T) -> Unit) {
    var tries by remember { mutableIntStateOf(0) }
    val found by produceState<Result<T>?>(null, key, tries) {
        value = null
        value = try {
            Result.success(load())
        } catch (e: IOException) {
            Result.failure(e)
        }
    }
    found?.onSuccess { return content(it) }
    Column(modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        val problem = found?.exceptionOrNull() ?: return@Column LoadingIndicator(Modifier.semantics { contentDescription = "Loading" })
        Text(problem.message.orEmpty(), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        FilledTonalButton({ tries++ }) { Text("Try again") }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StartButton(text: String, icon: Int, main: Boolean, onClick: () -> Unit) {
    val height = ButtonDefaults.MediumContainerHeight
    Button(
        onClick, ButtonDefaults.shapesFor(height),
        colors = if (main) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
        contentPadding = ButtonDefaults.contentPaddingFor(height, true),
    ) {
        Icon(painterResource(icon), null, Modifier.size(ButtonDefaults.iconSizeFor(height)))
        Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(height)))
        Text(text, style = ButtonDefaults.textStyleFor(height))
    }
}
