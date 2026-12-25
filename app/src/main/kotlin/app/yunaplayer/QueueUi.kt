package app.yunaplayer

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.observeState
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The songs that are lined up, in the order they play. A tap plays on from there, the handle moves a song. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(player: Player, onClose: () -> Unit) {
    val queue by produceState(player.queue(), player) {
        player.observeState(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED) { value = it.queue() }.observe()
    }
    var songs by remember { mutableStateOf(queue.map { it.second }) } // while a finger moves a song, only this changes
    LaunchedEffect(queue) { songs = queue.map { it.second } }
    val playing = rememberCurrentMediaItemState(player).mediaItem?.mediaId
    val button = rememberPlayPauseButtonState(player)
    var menu by remember { mutableStateOf<Song?>(null) }
    val list = rememberLazyListState(songs.indexOfFirst { it.id == playing }.coerceAtLeast(0))
    val scope = rememberCoroutineScope()
    val messages = remember { SnackbarHostState() }
    var message by remember { mutableStateOf<Job?>(null) }

    var dragged by remember { mutableStateOf<String?>(null) }
    var moved by remember { mutableFloatStateOf(0f) } // how far the finger has pulled the song away from its place in the list
    fun place(id: String) = Queue.place(id, songs.getOrNull(songs.indexOfFirst { it.id == id } - 1)?.id)
    // gives the dragged song the place of the one that its middle is over
    fun swap() {
        val shown = list.layoutInfo.visibleItemsInfo
        val own = shown.find { it.key == dragged } ?: return
        val middle = own.offset + moved + own.size / 2
        val other = shown.find { it.key != dragged && middle >= it.offset && middle < it.offset + it.size } ?: return
        val from = songs.indexOfFirst { it.id == dragged }
        val to = songs.indexOfFirst { it.id == other.key }
        // over the title of the similar songs, or the last swap is not on the screen yet
        if (from < 0 || to < 0 || (from < to) != (own.index < other.index)) return
        val place = if (from < to) other.offset + other.size - own.size else other.offset
        // a song that leaves the screen is let go, so the list has to scroll first
        if (place + own.size / 2 !in list.layoutInfo.viewportStartOffset..list.layoutInfo.viewportEndOffset) return
        moved -= place - own.offset
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset) // or the list follows its first song
        songs = songs.toMutableList().apply { add(to, removeAt(from)) }
    }
    val step = with(LocalDensity.current) { 8.dp.toPx() }
    LaunchedEffect(dragged) { // the list moves on while the song is held at one of its ends
        while (dragged != null) {
            withFrameNanos {}
            val own = list.layoutInfo.visibleItemsInfo.find { it.key == dragged } ?: continue
            val top = own.offset + moved
            val by = if (top < list.layoutInfo.viewportStartOffset) -step else if (top + own.size > list.layoutInfo.viewportEndOffset) step else continue
            moved += list.scrollBy(by)
            swap()
        }
    }

    ModalBottomSheet(onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Text("Queue", Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized)
        Box {
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
                val similar = songs.indexOfFirst { it.id in Queue.similar }
                val row: LazyListScope.(List<Song>) -> Unit = { part ->
                    items(part, { it.id }, { "song" }) { song ->
                        val now = song.id == playing
                        val held = song.id == dragged
                        fun shift(by: Int): Boolean {
                            val from = songs.indexOfFirst { it.id == song.id }
                            if (from + by !in songs.indices) return false
                            songs = songs.toMutableList().apply { add(from + by, removeAt(from)) }
                            place(song.id)
                            return true
                        }
                        fun remove() {
                            val undo = Queue.remove(song.id)
                            message?.cancel()
                            message = scope.launch {
                                if (messages.showSnackbar("Removed “${song.title}”", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) undo()
                            }
                        }
                        SongRow(
                            song, now, button.showPlay,
                            (if (held) Modifier.zIndex(1f).graphicsLayer { translationY = moved }.background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.large) else Modifier.animateItem())
                                .semantics {
                                    // the ways to do it without seeing the list
                                    if (!now) customActions = listOf(
                                        CustomAccessibilityAction("Move up") { shift(-1) },
                                        CustomAccessibilityAction("Move down") { shift(1) },
                                    )
                                },
                            {
                                if (now && button.showPlay && player.playbackState != Player.STATE_ENDED) button.onClick()
                                else queue.find { it.second.id == song.id }?.let {
                                    player.seekTo(it.first, 0)
                                    player.prepare() // after an error
                                    player.play()
                                }
                            },
                            { menu = song },
                        ) {
                            if (!now) Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(::remove) { Icon(painterResource(R.drawable.close), "Remove ${song.title}") }
                                val drop = {
                                    place(song.id)
                                    dragged = null
                                }
                                Icon(
                                    painterResource(R.drawable.drag_handle), null,
                                    Modifier.pointerInput(song.id) {
                                        detectDragGestures(
                                            onDragStart = {
                                                moved = 0f
                                                dragged = song.id
                                            },
                                            onDragEnd = drop,
                                            onDragCancel = drop,
                                        ) { change, by ->
                                            change.consume()
                                            moved += by.y
                                            swap()
                                        }
                                    }.padding(12.dp),
                                )
                            }
                        }
                    }
                }
                row(if (similar < 0) songs else songs.take(similar))
                if (similar >= 0) {
                    item("similar") {
                        Text(
                            "Similar songs, so that the music goes on", Modifier.animateItem().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
                            MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    row(songs.drop(similar))
                }
            }
            SnackbarHost(messages, Modifier.align(Alignment.BottomCenter))
        }
    }
    menu?.let { SongSheet(it, null) { menu = null } }
}

/** The songs in the order they play, each with its place in the player. */
private fun Player.queue() = generateSequence(currentTimeline.getFirstWindowIndex(shuffleModeEnabled).takeIf { it >= 0 }) { place ->
    currentTimeline.getNextWindowIndex(place, Player.REPEAT_MODE_OFF, shuffleModeEnabled).takeIf { it >= 0 }
}.map { it to getMediaItemAt(it).toSong() }.toList()
