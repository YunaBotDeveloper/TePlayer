package app.yunaplayer

import android.os.Bundle
import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.visible
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model by viewModels<SearchModel>()
    private val home by viewModels<HomeModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Account.open(this)
        Library.open(File(filesDir, "library.json"))
        setContent { YunaPlayerTheme { App(model, home) } }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun App(model: SearchModel, home: HomeModel) {
    val player = rememberPlayer()
    val song = rememberCurrentMediaItemState(player).mediaItem?.toSong()
    var shown by rememberSaveable { mutableStateOf<Int?>(null) } // the playlist on the screen, null is the start screen
    // Pages from YouTube on top of that, the newest last. shortcut: they are gone after Android closed the app in the background,
    // save them if that gets annoying
    var found by remember { mutableStateOf(emptyList<Page>()) }
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var menu by remember { mutableStateOf<Song?>(null) } // of the full-screen player
    var queue by remember { mutableStateOf(false) }
    var sleep by remember { mutableStateOf(false) }
    val pick: (Tab) -> Unit = {
        shown = null // a tap on the bar also leaves a playlist
        found = emptyList()
        tab = it
    }
    // Before the pages, whose own Back comes first. Back leaves the app from the first page only.
    BackHandler(tab != Tab.HOME && shown == null && found.isEmpty()) { tab = Tab.HOME }
    // A wide window has the pages along its side: a phone on its side is too low for a bar at the bottom.
    val wide = LocalWindowInfo.current.containerDpSize.width >= 600.dp
    val pages = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme

    // One number opens and closes the full-screen player, so that a finger and the Back gesture can take over from a tap and from
    // each other at any time. All movements along it are linear, the spring is in the number.
    val place = remember { Animatable(0f).apply { updateBounds(0f, 1f) } } // 1 is open
    val open = remember { SeekableTransitionState(false) } // only follows the number: its own animateTo turns round too late
    val move = rememberTransition(open, "player")
    LaunchedEffect(Unit) {
        snapshotFlow { place.value }.collect {
            if (it == 0f || it == 1f) open.snapTo(it == 1f) else open.seekTo(if (open.currentState) 1 - it else it, !open.currentState)
        }
    }
    fun go(to: Boolean, speed: Float = 0f) {
        scope.launch { place.animateTo(if (to) 1f else 0f, motion.slowSpatialSpec(), speed) }
    }
    LaunchedEffect(song == null) { if (song == null) place.snapTo(0f) }
    val height = LocalWindowInfo.current.containerSize.height.toFloat()
    val fast = with(LocalDensity.current) { 500.dp.toPx() } // in a second
    // a finger moves the player: up from the bar, or down again
    val pulls = Modifier.draggable(
        // never quite open under a finger: the bar would be hidden before it hears that the finger is gone
        rememberDraggableState { scope.launch { place.snapTo((place.value - it / height).coerceAtMost(.9999f)) } },
        Orientation.Vertical,
        onDragStopped = {
            // a quick finger decides by its direction, a slow one by a quarter of the way
            go(if (abs(it) > fast) it < 0 else place.value > (if (open.currentState) .75f else .25f), -it / height)
        },
    )
    val cover = coverColor(song?.cover.orEmpty())
    val playerColors = remember(colors, cover) { if (cover == null) colors else colors.tintedBy(cover) }

    val openArtist: (String) -> Unit = {
        found = found - Page.OfArtist(it) + Page.OfArtist(it)
        queue = false
        go(false)
    }

    CompositionLocalProvider(LocalArtist provides openArtist) {
        SharedTransitionLayout(Modifier.fillMaxSize()) {
            Row(
                Modifier.visible(song == null || !open.currentState || !open.targetState) // or a keyboard's focus would walk through what the player covers
                    .noTaps { open.currentState }, // while the player closes
            ) {
                if (wide) {
                    // its colour also fills the space beside the camera
                    NavigationRail(windowInsets = NavigationRailDefaults.windowInsets.union(WindowInsets.displayCutout.only(WindowInsetsSides.Start))) {
                        Spacer(Modifier.weight(1f))
                        Tab.entries.forEach { NavigationRailItem(tab == it, { pick(it) }, { TabIcon(it, tab == it) }, label = { Text(it.label) }) }
                        Spacer(Modifier.weight(1f))
                    }
                }
                Scaffold(
                    // the rail has taken the space of the phone's buttons and camera on its side
                    Modifier.weight(1f).consumeWindowInsets(if (wide) WindowInsets.safeDrawing.only(WindowInsetsSides.Start) else WindowInsets()),
                    bottomBar = {
                        run {
                            if (!wide || Library.problem != null || (player != null && song != null)) {
                                Column(
                                    // everything here floats, and the end of the list fades out behind it
                                    Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to colors.surface.copy(alpha = 0f), .35f to colors.surface))
                                        .windowInsetsPadding(BottomAppBarDefaults.windowInsets)
                                        .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
                                    Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
                                ) {
                                    Library.problem?.let {
                                        Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth(), MaterialTheme.shapes.large, colors.errorContainer) {
                                            Text(it, Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                    if (player != null && song != null) {
                                        val first = remember { MutableTransitionState(false) }.apply { targetState = true }
                                        AnimatedVisibility(first, enter = slideInVertically(motion.slowSpatialSpec()) { it }) {
                                            MaterialTheme(playerColors) { // the bar has the colour of the cover too
                                                PlayerBar(player, song, pulls, { go(true) }) {
                                                    move.AnimatedVisibility({ !it }, enter = EnterTransition.None, exit = ExitTransition.None) {
                                                        val corner by transition.animateDp({ along() }) { if (it == EnterExitState.Visible) 8.dp else 32.dp }
                                                        NowCover(player, song, RoundedCornerShape(corner), Modifier.sharedElement(rememberSharedContentState("cover"), this, { _, _ -> along() }))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (!wide) TabPill(tab, pick)
                                }
                            }
                        }
                    },
                ) { padding ->
                    // the phone's buttons can be at the side; on a tablet the rows would get too long to read
                    val page = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).fillMaxWidth().wrapContentWidth().widthIn(max = 840.dp)
                    SharedTransitionLayout { // its own one, so that a cover on its way to another page stays below the bar
                        AnimatedContent(
                            found.lastOrNull() ?: Library.playlists.find { it.id == shown },
                            page,
                            transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.defaultEffectsSpec()) },
                            contentKey = { if (it is Playlist) it.id else it },
                        ) { top ->
                            val travel: @Composable (Int) -> Modifier = {
                                Modifier.sharedElement(rememberSharedContentState(it), this@AnimatedContent, { _, _ -> motion.defaultSpatialSpec() })
                            }
                            val came = remember { SystemClock.uptimeMillis() } // the transition itself ends much later than it looks
                            Box(Modifier.noTaps { SystemClock.uptimeMillis() - came < ViewConfiguration.getDoubleTapTimeout() }) {
                                val back = { found = found.dropLast(1) }
                                when (top) {
                                    is Playlist -> PlaylistPage(top, player, padding, travel(top.id)) { shown = null }
                                    is Page.OfArtist -> ArtistPage(top.name, player, padding, { found += Page.OfAlbum(it) }, back)
                                    is Page.OfAlbum -> AlbumPage(top.album, player, padding, back)
                                    else -> pages.SaveableStateProvider(tab.name) { // each page keeps its place while another one shows
                                        when (tab) {
                                            Tab.HOME -> HomePage(home, player, padding, travel, { tab = Tab.SEARCH }) { shown = it }
                                            Tab.SEARCH -> SearchPage(model, player, padding)
                                            Tab.LIBRARY -> LibraryPage(player, padding, travel) { shown = it }
                                            Tab.SETTINGS -> SettingsPage(padding)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (player != null && song != null) {
                move.AnimatedVisibility({ it }, enter = slideInVertically(along()) { it }, exit = slideOutVertically(along()) { it }) {
                    val top by transition.animateDp({ along() }) { if (it == EnterExitState.Visible) 0.dp else 48.dp }
                    val page by animateColorAsState(playerColors.surface, motion.slowEffectsSpec())
                    MaterialTheme(playerColors) {
                        Surface(
                            Modifier.fillMaxSize().semantics { paneTitle = "Player" }.then(pulls)
                                .noTaps { !open.currentState }, // not the state of this transition: it can stay "closed" after a small pull
                            shape = RoundedCornerShape(topStart = top, topEnd = top),
                            color = page,
                            contentColor = playerColors.onSurface, // by itself it is black for every colour on the way
                        ) {
                            FullPlayer(player, song, { go(false) }, { queue = true }, { menu = song }, { sleep = true }) { filling, sign ->
                                val corner by transition.animateDp({ along() }) { if (it != EnterExitState.Visible) 12.dp else if (filling) 0.dp else 32.dp }
                                NowCover(
                                    player, song, RoundedCornerShape(corner),
                                    Modifier.sharedElement(rememberSharedContentState("cover"), this@AnimatedVisibility, { _, _ -> along() })
                                        .then(if (filling) Modifier.fillMaxSize().melt(page) else Modifier.aspectRatio(1f)),
                                    large = true, shrink = !filling, sign = sign,
                                )
                            }
                        }
                    }
                }
            }
        }
        // Only here while the player is open: the newest handler gets Back, and the page behind may have added its own in the meantime.
        // currentState too: while a finger pulls the player down the target is already "closed".
        if (open.currentState || open.targetState) {
            PredictiveBackHandler { finger ->
                val from = place.value // it may still be on its way
                val stay = place.targetValue > 0f // no if it was closing already
                try {
                    finger.collect { place.snapTo(from * (1 - it.progress * .3f)) }
                } catch (e: CancellationException) {
                    go(stay)
                    throw e
                }
                go(false)
            }
        }
        menu?.let { SongSheet(it, null, { sleep = true }) { menu = null } }
        if (sleep) SleepSheet { sleep = false }
        if (queue && player != null) QueueSheet(player) { queue = false }
    }
}

@Composable
private fun TabIcon(tab: Tab, chosen: Boolean) = Icon(painterResource(if (chosen) tab.chosen else tab.icon), null)

/** The pages as a floating pill of icons. The page that shows has a lighter pill behind its icon. */
@Composable
private fun TabPill(tab: Tab, pick: (Tab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth(), CircleShape, colors.surfaceContainerHigh, shadowElevation = 3.dp) {
        Row(Modifier.selectableGroup().padding(6.dp)) {
            Tab.entries.forEach {
                val behind by animateColorAsState(if (tab == it) colors.surfaceBright else colors.surfaceBright.copy(alpha = 0f), MaterialTheme.motionScheme.fastEffectsSpec())
                Box(
                    Modifier.weight(1f).height(48.dp).clip(CircleShape).background(behind)
                        .selectable(tab == it, role = Role.Tab) { pick(it) }.semantics { contentDescription = it.label },
                    Alignment.Center,
                ) { TabIcon(it, tab == it) }
            }
        }
    }
}

/** For a page that is just coming: the second of two quick taps would hit whatever is under the finger now. Swipes go through. */
private fun Modifier.noTaps(coming: () -> Boolean) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { if (coming() && it.changedToDown()) it.consume() }
    }
}

private fun <T> along() = tween<T>(400, easing = LinearEasing)
