package app.yunaplayer

import android.animation.ValueAnimator
import android.text.format.DateUtils
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.media3.ui.compose.state.rememberRepeatButtonState
import androidx.media3.ui.compose.state.rememberShuffleButtonState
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
        shape = MaterialTheme.shapes.large,
        color = animateColorAsState(colors.secondaryContainer, MaterialTheme.motionScheme.slowEffectsSpec()).value,
        contentColor = colors.onSecondaryContainer,
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.drawBehind {
                if (progress.durationMs > 0) {
                    val line = Size(size.width * progress.currentPositionMs / progress.durationMs, 2.dp.toPx())
                    drawRect(colors.primary, Offset(0f, size.height - line.height), line)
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
                    color = if (problem == null) LocalContentColor.current.copy(alpha = .8f) else colors.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (!largeText()) Heart(song) // the title needs the room, and there is one in the full-screen player
            val play = rememberPlayPauseButtonState(player)
            IconButton(play::onClick, enabled = play.isEnabled) {
                Icon(painterResource(if (play.showPlay) R.drawable.play else R.drawable.pause), if (play.showPlay) "Play" else "Pause", Modifier.size(28.dp))
            }
            val next = rememberNextButtonState(player)
            IconButton(next::onClick, enabled = next.isEnabled) { Icon(painterResource(R.drawable.next), "Next") }
        }
    }
}

/** Everything on the full-screen player. Its colours come from the theme around it. [cover] is asked for one that fills its place, or for a square one, and for a sign while the song loads. */
@Composable
fun FullPlayer(player: Player, song: Song, onClose: () -> Unit, onQueue: () -> Unit, onMenu: () -> Unit, onSleep: () -> Unit, cover: @Composable (filling: Boolean, sign: Boolean) -> Unit) {
    val window = LocalWindowInfo.current.containerDpSize
    val low = window.height < 480.dp
    val scroll = rememberScrollState()
    var lyrics by remember { mutableStateOf(false) } // in place of the cover
    val page = MaterialTheme.colorScheme.surface
    // not safeDrawing: up to Android 10 the keyboard can leave its space in there after it is gone
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val beside = window.width >= 600.dp && window.width > window.height // the cover beside the buttons
    Box(Modifier.fillMaxSize()) {
        // it only scrolls when it does not fit, so that a finger can pull the player down from anywhere
        if (beside) {
            Row(
                Modifier.fillMaxSize().windowInsetsPadding(bars).padding(horizontal = 64.dp, vertical = 8.dp),
                Arrangement.spacedBy(32.dp), Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
                    cover(false, !lyrics)
                    if (lyrics) LyricsPane(player, song, Modifier.fillMaxSize().background(page))
                }
                Box(Modifier.weight(1f), Alignment.Center) {
                    Column(Modifier.widthIn(max = 480.dp).verticalScroll(scroll, scroll.maxValue > 0)) { Controls(player, song, low) }
                }
            }
        } else {
            // the cover reaches the edges of the screen and what is left of its height, and melts into the page above the title
            val top = bars.asPaddingValues().calculateTopPadding() + 56.dp // the buttons at the top
            Column(Modifier.fillMaxSize().verticalScroll(scroll, scroll.maxValue > 0)) {
                Spacer(Modifier.height(top)) // keeps the title below those buttons when there is no room for a cover
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    // up to the top of the screen: what is too high for its place is centred, so half of it is moved
                    if (maxHeight > 24.dp) Box(Modifier.offset(y = -top / 2).requiredHeight(maxHeight + top)) {
                        cover(true, !lyrics) // the sign would shine through the lyrics
                        if (lyrics) Box(Modifier.fillMaxSize().background(page.copy(alpha = .85f)))
                    }
                    if (lyrics) LyricsPane(player, song, Modifier.fillMaxSize())
                }
                Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).windowInsetsPadding(bars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(horizontal = 24.dp)) {
                    Controls(player, song, low)
                    // down here a thumb reaches them
                    Row(Modifier.padding(top = 16.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        UpNext(player, Modifier.weight(1f), onQueue)
                        LyricsButton(lyrics) { lyrics = it }
                        More(song, onMenu)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().windowInsetsPadding(bars)) {
            val corner = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            Box(corner) { BarButton(R.drawable.down, "Close the player", onClick = onClose) }
            val sleep = sleepText()
            if (!beside && sleep != null) SleepSign(sleep, Modifier.align(Alignment.TopCenter).padding(top = 4.dp), onSleep)
            // a phone on its side has no room for them below the other buttons
            if (beside) Row(corner.align(Alignment.TopEnd)) {
                if (sleep != null) SleepSign(sleep, Modifier, onSleep)
                LyricsButton(lyrics) { lyrics = it }
                IconButton(onQueue) { Icon(painterResource(R.drawable.queue), "Queue") }
                More(song, onMenu)
            }
        }
    }
}

/** Says when the music stops, a tap changes it. */
@Composable
private fun SleepSign(text: String, modifier: Modifier, onSleep: () -> Unit) =
    TextButton(onSleep, modifier, colors = ButtonDefaults.textButtonColors(MaterialTheme.colorScheme.surface.copy(alpha = .5f), LocalContentColor.current), contentPadding = ButtonDefaults.TextButtonWithIconContentPadding) {
        Icon(painterResource(R.drawable.bedtime), null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(text, maxLines = 1)
    }

@Composable
private fun LyricsButton(on: Boolean, onChange: (Boolean) -> Unit) =
    FilledTonalIconToggleButton(on, onChange, colors = onOffColors()) { Icon(painterResource(R.drawable.lyrics), "Lyrics") }

/** What is on has a disc behind it: a colour alone would not tell, the player's colours change with every cover. */
@Composable
private fun onOffColors() = IconButtonDefaults.filledTonalIconToggleButtonColors(
    containerColor = Color.Transparent,
    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer, checkedContentColor = MaterialTheme.colorScheme.primary,
)

@Composable
private fun More(song: Song, onMenu: () -> Unit) = IconButton(onMenu) { Icon(painterResource(R.drawable.more), "More for ${song.title}") }

/** Opens the queue, and says which song comes next. */
@OptIn(UnstableApi::class)
@Composable
private fun UpNext(player: Player, modifier: Modifier, onQueue: () -> Unit) {
    val next by produceState<String?>(null, player) {
        player.observeState(
            Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED,
        ) {
            val item = when {
                it.repeatMode == Player.REPEAT_MODE_ONE -> it.currentMediaItem
                it.hasNextMediaItem() -> it.getMediaItemAt(it.nextMediaItemIndex)
                else -> null
            }
            value = item?.toSong()?.title
        }.observe()
    }
    Surface(onQueue, modifier, shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.queue), "Queue")
            Text(next?.takeIf { !SleepTimer.afterSong }?.let { "Up next: $it" } ?: "Queue", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The cover of the song that plays, with a moving [sign] while it loads. With [shrink] it is smaller while the song is paused. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NowCover(player: Player, song: Song, shape: Shape, modifier: Modifier, large: Boolean = false, shrink: Boolean = true, sign: Boolean = true) {
    val size by animateFloatAsState(if (shrink && rememberPlayPauseButtonState(player).showPlay) .86f else 1f, MaterialTheme.motionScheme.defaultSpatialSpec())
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
        AnimatedVisibility(loading && sign, Modifier.sizeIn(maxWidth = 96.dp, maxHeight = 96.dp).fillMaxSize(.75f), enter = fadeIn(tween(100, 200)), exit = fadeOut()) {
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
                val openArtist = LocalArtist.current
                Text(
                    problem ?: song.artist,
                    if (problem != null) Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    else Modifier.clickable(song.artist.isNotBlank(), "Go to artist") { openArtist(song.artist) },
                    color = if (problem == null) colors.onSurfaceVariant else colors.error,
                    maxLines = if (problem == null) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        Heart(song)
    }
    Spacer(Modifier.height(if (low) 0.dp else 8.dp))
    Position(player, song)
    Spacer(Modifier.height(if (low) 8.dp else 24.dp))
    val previous = rememberPreviousButtonState(player)
    val next = rememberNextButtonState(player)
    val shuffle = rememberShuffleButtonState(player)
    val repeat = rememberRepeatButtonState(player, listOf(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL, Player.REPEAT_MODE_ONE))
    val mode = repeat.repeatModeState
    val onOff = onOffColors()
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        FilledTonalIconToggleButton(shuffle.shuffleOn, { shuffle.onClick() }, enabled = shuffle.isEnabled, colors = onOff) {
            Icon(painterResource(R.drawable.shuffle), "Shuffle")
        }
        // plain large signs, no discs
        IconButton(previous::onClick, Modifier.size(64.dp), previous.isEnabled) { Icon(painterResource(R.drawable.previous), "Previous", Modifier.size(44.dp)) }
        val play = rememberPlayPauseButtonState(player)
        IconButton(play::onClick, Modifier.size(if (low) 64.dp else 80.dp), play.isEnabled) {
            Icon(painterResource(if (play.showPlay) R.drawable.play else R.drawable.pause), if (play.showPlay) "Play" else "Pause", Modifier.size(if (low) 48.dp else 64.dp))
        }
        IconButton(next::onClick, Modifier.size(64.dp), next.isEnabled) { Icon(painterResource(R.drawable.next), "Next", Modifier.size(44.dp)) }
        FilledTonalIconToggleButton(
            mode != Player.REPEAT_MODE_OFF, { repeat.onClick() },
            Modifier.semantics {
                stateDescription = when (mode) {
                    Player.REPEAT_MODE_ONE -> "This song"
                    Player.REPEAT_MODE_ALL -> "All songs"
                    else -> "Off"
                }
            },
            repeat.isEnabled, colors = onOff,
        ) { Icon(painterResource(if (mode == Player.REPEAT_MODE_ONE) R.drawable.repeat_one else R.drawable.repeat), "Repeat") }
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
