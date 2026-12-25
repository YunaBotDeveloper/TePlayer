package app.yunaplayer

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import kotlinx.coroutines.delay

/** The lyrics of the song. They are only asked for while this shows, because that tells lrc.red and lrclib.net the title and the artist. */
@Composable
fun LyricsPane(player: Player, song: Song, modifier: Modifier) = Loaded(song.id, modifier, { Lyrics.of(song) }) { lines ->
    if (lines.isNotEmpty()) Lines(player, lines, modifier)
    else Box(modifier.padding(horizontal = 24.dp), Alignment.Center) {
        Text("No lyrics found for this song", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    }
}

/** With times the line that is sung is bright and stays in the middle, word by word if their times are known, and a tap on a line goes there. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun Lines(player: Player, lines: List<LyricLine>, modifier: Modifier) {
    val timed = lines.first().at != null
    // the position comes in steps, without the 200 a line that was tapped would not be the bright one right away
    val now = lines.lineAt(rememberProgressStateWithTickInterval(player, 200).currentPositionMs + 200)
    val list = remember(lines) { LazyListState() }
    // whoever scrolls wants to read elsewhere, so the list waits a moment before it follows the song again
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var away by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) {
        if (dragged) away = true
        else if (away) {
            delay(4000)
            away = false
        }
    }
    LaunchedEffect(lines, now, away) { if (now >= 0 && !away) list.animateScrollToItem(now) }
    val colors = MaterialTheme.colorScheme
    val dim = colors.onSurface.copy(alpha = .55f)
    BoxWithConstraints(modifier) {
        LazyColumn(
            // the ends fade out
            Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.Transparent, .12f to Color.Black, .88f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            },
            list,
            // a line that is scrolled to stops below the upper space
            if (timed) PaddingValues(top = maxHeight * .35f, bottom = maxHeight * .5f) else PaddingValues(vertical = maxHeight * .12f),
        ) {
            itemsIndexed(lines) { index, line ->
                val color by animateColorAsState(if (!timed || index == now) colors.onSurface else dim, MaterialTheme.motionScheme.defaultEffectsSpec())
                val text = line.text.ifEmpty { if (timed) "♪" else "" }
                val sung = if (index == now && line.words.isNotEmpty()) sungOf(line, player) else text.length
                Text(
                    buildAnnotatedString {
                        append(text)
                        addStyle(SpanStyle(dim), sung, text.length)
                    },
                    (if (line.at == null) Modifier else Modifier.clickable(onClickLabel = "Go to this line") { player.seekTo(line.at) })
                        .fillMaxWidth()
                        .clearAndSetSemantics { // the plain text, or a screen reader would hear of a change with every word
                            this.text = AnnotatedString(text)
                            if (index == now) stateDescription = "Now"
                        }
                        .padding(horizontal = 24.dp, vertical = if (timed) 10.dp else 4.dp),
                    color,
                    style = if (timed) MaterialTheme.typography.headlineSmallEmphasized else MaterialTheme.typography.titleMedium,
                )
            }
            val source = if (lines.any { it.words.isNotEmpty() }) "lrc.red" else "LRCLIB"
            item { Text("Lyrics from $source", Modifier.padding(horizontal = 24.dp, vertical = 16.dp), colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

/** How many characters of the [line] have been sung. Words need smaller steps than lines, so only the line that is sung asks for this. */
@Composable
private fun sungOf(line: LyricLine, player: Player) = produceState(line.sung(player.currentPosition), line, player) {
    while (true) {
        delay(50)
        withFrameNanos {} // waits while the app is not on the screen
        value = line.sung(player.currentPosition)
    }
}.value
