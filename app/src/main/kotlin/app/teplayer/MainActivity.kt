package app.teplayer

import android.os.Bundle
import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.visible
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Account.open(this)
        Library.open(File(filesDir, "library.json"))
        setContent { TePlayerTheme { App(model) } }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun App(model: SearchModel) {
    val player = rememberPlayer()
    val song = rememberCurrentMediaItemState(player).mediaItem?.toSong()
    var shown by rememberSaveable { mutableStateOf<Int?>(null) } // the playlist on the screen, null is the start screen
    var menu by remember { mutableStateOf<Song?>(null) } // of the full-screen player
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

    SharedTransitionLayout(Modifier.fillMaxSize()) {
        Scaffold(
            Modifier.visible(song == null || !open.currentState || !open.targetState) // or a keyboard's focus would walk through what the player covers
                .noTaps { open.currentState }, // while the player closes
            bottomBar = {
                Column(
                    // the end of the list fades out behind the bar, and does not show behind the phone's own buttons
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to colors.surface.copy(alpha = 0f), .5f to colors.surface))
                        .windowInsetsPadding(BottomAppBarDefaults.windowInsets).padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Library.problem?.let {
                        Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(bottom = 8.dp), MaterialTheme.shapes.large, colors.errorContainer) {
                            Text(it, Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (player != null && song != null) {
                        val first = remember { MutableTransitionState(false) }.apply { targetState = true }
                        AnimatedVisibility(first, enter = slideInVertically(motion.slowSpatialSpec()) { it }) {
                            PlayerBar(player, song, pulls, { go(true) }) {
                                move.AnimatedVisibility({ !it }, enter = EnterTransition.None, exit = ExitTransition.None) {
                                    val corner by transition.animateDp({ along() }) { if (it == EnterExitState.Visible) 12.dp else 32.dp }
                                    NowCover(player, song, RoundedCornerShape(corner), Modifier.sharedElement(rememberSharedContentState("cover"), this, { _, _ -> along() }))
                                }
                            }
                        }
                    }
                }
            },
        ) { padding ->
            // the phone's buttons can be at the side; on a tablet the rows would get too long to read
            val page = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).fillMaxWidth().wrapContentWidth().widthIn(max = 840.dp)
            SharedTransitionLayout { // its own one, so that a cover on its way to another page stays below the bar
                AnimatedContent(
                    Library.playlists.find { it.id == shown },
                    page,
                    transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.defaultEffectsSpec()) },
                    contentKey = { it?.id },
                ) { playlist ->
                    val travel: @Composable (Int) -> Modifier = {
                        Modifier.sharedElement(rememberSharedContentState(it), this@AnimatedContent, { _, _ -> motion.defaultSpatialSpec() })
                    }
                    val came = remember { SystemClock.uptimeMillis() } // the transition itself ends much later than it looks
                    Box(Modifier.noTaps { SystemClock.uptimeMillis() - came < ViewConfiguration.getDoubleTapTimeout() }) {
                        if (playlist == null) pages.SaveableStateProvider("start") { StartPage(model, player, padding, travel) { shown = it } }
                        else PlaylistPage(playlist, player, padding, travel(playlist.id)) { shown = null }
                    }
                }
            }
        }
        if (player != null && song != null) {
            move.AnimatedVisibility({ it }, enter = slideInVertically(along()) { it }, exit = slideOutVertically(along()) { it }) {
                val top by transition.animateDp({ along() }) { if (it == EnterExitState.Visible) 0.dp else 48.dp }
                MaterialTheme(playerColors) {
                    Surface(
                        Modifier.fillMaxSize().semantics { paneTitle = "Player" }.then(pulls).noTaps { transition.currentState != EnterExitState.Visible },
                        shape = RoundedCornerShape(topStart = top, topEnd = top),
                        color = animateColorAsState(playerColors.surface, motion.slowEffectsSpec()).value,
                        contentColor = playerColors.onSurface, // by itself it is black for every colour on the way
                    ) {
                        FullPlayer(player, song, { go(false) }, { menu = song }) {
                            val corner by transition.animateDp({ along() }) { if (it == EnterExitState.Visible) 32.dp else 12.dp }
                            NowCover(
                                player, song, RoundedCornerShape(corner),
                                Modifier.sharedElement(rememberSharedContentState("cover"), this@AnimatedVisibility, { _, _ -> along() }).aspectRatio(1f), large = true,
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
    menu?.let { SongSheet(it, null) { menu = null } }
}

/** For a page that is just coming: the second of two quick taps would hit whatever is under the finger now. Swipes go through. */
private fun Modifier.noTaps(coming: () -> Boolean) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { if (coming() && it.changedToDown()) it.consume() }
    }
}

private fun <T> along() = tween<T>(400, easing = LinearEasing)
