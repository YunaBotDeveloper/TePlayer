package app.teplayer

import android.animation.ValueAnimator
import android.text.format.DateUtils
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.observeState
import androidx.media3.ui.compose.state.rememberErrorState
import androidx.media3.ui.compose.state.rememberNextButtonState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberPreviousButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The bar at the bottom with the song that plays. It fills up as the song goes on, and a tap opens the full-screen player. */
@OptIn(UnstableApi::class)
@Composable
fun PlayerBar(player: Player, song: Song, modifier: Modifier, onOpen: () -> Unit, cover: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val progress = rememberProgressStateWithTickInterval(player, 1000)
    Surface(
        onClick = onOpen,
        modifier = modifier.widthIn(max = 640.dp).semantics { onClick("Open the player", null) },
        shape = MaterialTheme.shapes.largeIncreased,
        color = colors.surfaceContainerHigh,
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.drawBehind {
                if (progress.durationMs > 0) {
                    val done = size.width * progress.currentPositionMs / progress.durationMs
                    drawRect(colors.secondaryContainer, size = Size(done, size.height))
                    drawRect(colors.primary, Offset(0f, size.height - 3.dp.toPx()), Size(done, 3.dp.toPx())) // the fill alone hardly shows in light colours
                }
            }.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(48.dp), propagateMinConstraints = true) { cover() }
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp)) {
                // the moving title does not follow the phone's "remove animations" by itself
                Text(
                    song.title,
                    if (ValueAnimator.areAnimatorsEnabled()) Modifier.basicMarquee() else Modifier,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                val problem = problem(player)?.let { "Can't play it" } // the reason needs more room, the full-screen player shows it
                Text(
                    problem ?: song.artist,
                    Modifier.semantics { if (problem != null) liveRegion = LiveRegionMode.Polite },
                    color = if (problem == null) colors.onSurfaceVariant else colors.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (!largeText()) Heart(song) // the title needs the room, and there is one in the full-screen player
            PlayButton(player, 24.dp, 24.dp, 16.dp, 8.dp, Modifier.size(48.dp))
            val next = rememberNextButtonState(player)
            IconButton(next::onClick, enabled = next.isEnabled) { Icon(painterResource(R.drawable.next), "Next") }
        }
    }
}

/** Everything on the full-screen player. Its colours come from the theme around it. */
@Composable
fun FullPlayer(player: Player, song: Song, onClose: () -> Unit, onMenu: () -> Unit, cover: @Composable () -> Unit) {
    val window = LocalWindowInfo.current.containerDpSize
    val low = window.height < 480.dp
    val scroll = rememberScrollState()
    // not safeDrawing: up to Android 10 the keyboard can leave its space in there after it is gone
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
        val corner = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        IconButton(onClose, corner) { Icon(painterResource(R.drawable.down), "Close the player", Modifier.size(32.dp)) }
        IconButton(onMenu, corner.align(Alignment.TopEnd)) { Icon(painterResource(R.drawable.more), "More for ${song.title}") }
        // it only scrolls when it does not fit, so that a finger can pull the player down from anywhere
        if (window.width >= 600.dp && window.width > window.height) {
            Row(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 8.dp), Arrangement.spacedBy(32.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { cover() }
                Box(Modifier.weight(1f), Alignment.Center) {
                    Column(Modifier.widthIn(max = 480.dp).verticalScroll(scroll, scroll.maxValue > 0)) { Controls(player, song, low) }
                }
            }
        } else {
            Column(
                Modifier.align(Alignment.TopCenter).padding(top = 56.dp).widthIn(max = 560.dp).fillMaxSize().verticalScroll(scroll, scroll.maxValue > 0)
                    .padding(horizontal = 24.dp),
            ) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { if (maxHeight > 80.dp) cover() }
                Spacer(Modifier.height(24.dp))
                Controls(player, song, low)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** The cover of the song that plays: smaller while it is paused, with a moving sign while it loads. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NowCover(player: Player, song: Song, shape: Shape, modifier: Modifier, large: Boolean = false) {
    val size by animateFloatAsState(if (rememberPlayPauseButtonState(player).showPlay) .86f else 1f, MaterialTheme.motionScheme.defaultSpatialSpec())
    val loading by produceState(false, player) {
        player.observeState(Player.EVENT_PLAYBACK_STATE_CHANGED) { value = it.playbackState == Player.STATE_BUFFERING }.observe()
    }
    Box(
        modifier.graphicsLayer {
            scaleX = size
            scaleY = size
        },
        Alignment.Center,
    ) {
        Cover(song.cover, shape, Modifier.fillMaxSize(), large)
        AnimatedVisibility(loading, Modifier.sizeIn(maxWidth = 96.dp, maxHeight = 96.dp).fillMaxSize(.75f), enter = fadeIn(tween(100, 200)), exit = fadeOut()) {
            ContainedLoadingIndicator(Modifier.fillMaxSize().semantics { contentDescription = "Loading" })
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ColumnScope.Controls(player: Player, song: Song, low: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp).semantics(mergeDescendants = true) {}) {
            Text(
                song.title,
                autoSize = TextAutoSize.StepBased(18.sp, 28.sp, 1.sp),
                maxLines = if (low) 2 else 3,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.headlineMediumEmphasized.copy(lineHeight = 1.3.em),
            )
            val problem = problem(player)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // with some covers the artist is as red as an error
                if (problem != null) Icon(painterResource(R.drawable.error), null, Modifier.padding(end = 8.dp).size(20.dp), colors.error)
                Text(
                    problem ?: song.artist,
                    Modifier.semantics { if (problem != null) liveRegion = LiveRegionMode.Polite },
                    color = if (problem == null) colors.onSurfaceVariant else colors.error,
                    maxLines = if (problem == null) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        val liked = Library.isLiked(song)
        FilledTonalIconToggleButton(
            liked, { Library.toggleLike(song) },
            IconButtonDefaults.toggleableShapes(IconButtonDefaults.mediumRoundShape, IconButtonDefaults.mediumPressedShape, IconButtonDefaults.mediumSquareShape),
            Modifier.size(56.dp),
            colors = IconButtonDefaults.filledTonalIconToggleButtonColors(checkedContainerColor = colors.secondaryContainer, checkedContentColor = colors.primary),
        ) { Icon(painterResource(if (liked) R.drawable.heart_filled else R.drawable.heart), "Like") }
    }
    Spacer(Modifier.height(if (low) 0.dp else 8.dp))
    Position(player, song)
    Spacer(Modifier.height(if (low) 8.dp else 24.dp))
    val height = if (low) 64.dp else 96.dp
    val previous = rememberPreviousButtonState(player)
    val next = rememberNextButtonState(player)
    val fingers = remember { List(3) { MutableInteractionSource() } }
    val round = IconButtonShapes(CircleShape, IconButtonDefaults.largePressedShape)
    // the pressed button grows and pushes its neighbours; without a weight they would fall into a menu
    ButtonGroup({}, Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        customItem({
            FilledTonalIconButton(previous::onClick, round, Modifier.weight(1f).height(height).animateWidth(fingers[0]), previous.isEnabled, interactionSource = fingers[0]) {
                Icon(painterResource(R.drawable.previous), "Previous", Modifier.size(IconButtonDefaults.largeIconSize))
            }
        }, {})
        customItem({ PlayButton(player, 40.dp, height / 2, 28.dp, 16.dp, Modifier.weight(1.7f).height(height).animateWidth(fingers[1]), fingers[1]) }, {})
        customItem({
            FilledTonalIconButton(next::onClick, round, Modifier.weight(1f).height(height).animateWidth(fingers[2]), next.isEnabled, interactionSource = fingers[2]) {
                Icon(painterResource(R.drawable.next), "Next", Modifier.size(IconButtonDefaults.largeIconSize))
            }
        }, {})
    }
}

/** Round while paused, with corners while the song plays. */
@OptIn(UnstableApi::class)
@Composable
private fun PlayButton(player: Player, icon: Dp, round: Dp, square: Dp, pressed: Dp, modifier: Modifier, finger: MutableInteractionSource = remember { MutableInteractionSource() }) {
    val state = rememberPlayPauseButtonState(player)
    val down by finger.collectIsPressedAsState()
    // by hand: the button's own shapes jump when they change while nobody touches it
    val corner by animateDpAsState(if (down) pressed else if (state.showPlay) round else square, MaterialTheme.motionScheme.fastSpatialSpec())
    FilledIconButton(state::onClick, modifier, state.isEnabled, RoundedCornerShape(corner.coerceAtLeast(0.dp)), interactionSource = finger) {
        Icon(painterResource(if (state.showPlay) R.drawable.play else R.drawable.pause), if (state.showPlay) "Play" else "Pause", Modifier.size(icon))
    }
}

/** Where the song is, and how long it is. The time follows the finger, the song jumps when it lets go. */
@OptIn(UnstableApi::class)
@Composable
private fun Position(player: Player, song: Song) {
    val colors = MaterialTheme.colorScheme
    val progress = rememberProgressStateWithTickInterval(player, 200)
    var finger by remember(song.id) { mutableStateOf<Float?>(null) }
    val length = if (progress.durationMs > 0) progress.durationMs else song.seconds * 1000
    val position = finger?.let { it * length } ?: progress.currentPositionMs.toFloat()
    val slider = remember { SliderState() }
    var old by remember(song.id) { mutableStateOf(slider.isDragging) } // the finger still holds the song before, this one must not jump
    slider.value = if (length > 0) position / length else 0f
    val at = DateUtils.formatElapsedTime(position.toLong() / 1000)
    val of = DateUtils.formatElapsedTime(length / 1000)
    val paused = rememberPlayPauseButtonState(player).showPlay
    val line = with(LocalDensity.current) { Stroke(6.dp.toPx(), cap = StrokeCap.Round) }
    val touch = remember { MutableInteractionSource() }
    BoxWithConstraints {
        val gap = 11.dp / maxWidth // from the middle of the thumb to the lines on both sides, whose round ends reach 3 dp further
        Slider(
            slider,
            onValueChange = { if (!old) finger = it },
            // It reaches 20 dp beyond both ends of the line, or a finger beside the start of the song would miss the thumb.
            // Without the exclusion, dragging from there is taken as the Back gesture.
            modifier = Modifier.requiredWidth(maxWidth + 40.dp).height(48.dp).systemGestureExclusion().semantics {
                contentDescription = "Position in song"
                stateDescription = "$at of $of"
            },
            enabled = progress.durationMs > 0,
            onValueChangeFinished = {
                finger?.let { player.seekTo((it * length).toLong()) }
                finger = null
                old = false
            },
            interactionSource = touch,
            thumb = { SliderDefaults.Thumb(touch, Modifier.padding(horizontal = 20.dp), thumbSize = DpSize(4.dp, 32.dp)) },
            track = { state ->
                val rest = colors.onSurfaceVariant.copy(alpha = .4f)
                LinearWavyProgressIndicator(
                    { (state.value - gap).coerceAtLeast(0f) },
                    Modifier.fillMaxWidth().height(16.dp).clearAndSetSemantics {}.drawBehind {
                        val start = size.width * (state.value + gap)
                        val end = size.width - line.width / 2
                        if (start < end) {
                            drawLine(rest, Offset(start, center.y), Offset(end, center.y), line.width, StrokeCap.Round)
                            drawCircle(colors.primary, 2.dp.toPx(), Offset(end, center.y)) // Material's sign for the end of a faint line
                        }
                    },
                    colors.primary, Color.Transparent, line, line, gapSize = 0.dp, stopSize = 0.dp,
                    amplitude = { if (paused) 0f else WavyProgressIndicatorDefaults.indicatorAmplitude(it) }, // it goes there slowly by itself
                )
            },
        )
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        val style = MaterialTheme.typography.labelLarge.copy(colors.onSurfaceVariant, fontFeatureSettings = "tnum")
        Text(at, style = style)
        if (Account.isPremium(song.id)) Text("256 kbps", style = style)
        Text(of, style = style)
    }
}

/** Why the song does not play, or null. Play tries again. */
@OptIn(UnstableApi::class)
@Composable
private fun problem(player: Player): String? = rememberErrorState(player).error?.let {
    // PlaybackService uses this exception for a song that will never play, with the reason in it
    (it.cause as? FileNotFoundException)?.message ?: "Can't play this song. Check your connection or try later"
}

/** The colour the full-screen player takes from the cover, or null when there is none. */
@Composable
fun coverColor(cover: String): Color? {
    val context = LocalContext.current
    return produceState<Color?>(null, cover) {
        val request = ImageRequest.Builder(context).data(cover).allowHardware(false).build() // the pixels of a hardware bitmap can't be read
        val picture = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        value = picture?.let { withContext(Dispatchers.Default) { mainColor(it) } }
    }.value
}
