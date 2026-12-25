package app.yunaplayer

import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Makes a playlist from a name, or copies one from a link or from the user's account. */
@Composable
fun AddDialog(onClose: () -> Unit, onAdded: (Int) -> Unit) = PlaylistDialog(
    title = "Add a playlist",
    confirm = { if (isLink(it)) "Copy" else "Create" },
    label = "Name or link",
    hint = "Paste a link from YouTube Music to copy that playlist or album",
    account = remember { Account.signedIn }, // stays, or the message that YouTube ended the sign-in would go with the list
    onClose = onClose,
) { onAdded(if (isLink(it)) Library.addFromLink(it) else Library.create(it)) }

private fun isLink(text: String) = "://" in text || "list=" in text

/** Asks for the name of a playlist. [onConfirm] can take a while; its IOException is shown and what was typed stays. */
@Composable
fun PlaylistDialog(
    title: String,
    confirm: (String) -> String,
    name: String = "",
    label: String = "Name",
    hint: String? = null,
    account: Boolean = false,
    onClose: () -> Unit,
    onConfirm: suspend (String) -> Unit,
) {
    // all of this stays out of the dialog, which Android builds anew when the text size changes
    val field = rememberTextFieldState(name, TextRange(0, name.length))
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope() // closing the dialog stops the work
    val typed = field.text.toString().trim()
    fun start(text: String) {
        if (busy || text.isEmpty()) return
        busy = true // not in the coroutine, which only starts after a second tap may have come
        problem = null
        scope.launch {
            try {
                onConfirm(text)
                onClose()
            } catch (e: IOException) {
                problem = e.message
            } finally {
                busy = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        modifier = if (account) Modifier.padding(vertical = 16.dp) else Modifier, // or many playlists fill the screen from edge to edge
        // Android 8 gives the focus to the first thing that can take it, and in the field below it opens the keyboard
        title = { Text(title, if (account) Modifier.focusTarget() else Modifier) },
        text = {
            val scroll = rememberScrollState()
            LaunchedEffect(busy, problem) { scroll.animateScrollTo(0) } // progress and problem are at the top, the tapped playlist can be far below
            Column(Modifier.verticalScroll(scroll)) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { if (!account) focus.requestFocus() } // the keyboard would cover the playlists of the account
                OutlinedTextField(
                    field,
                    Modifier.fillMaxWidth().focusRequester(focus).semantics { problem?.let { error(it) } },
                    enabled = !busy,
                    label = { Text(label) },
                    supportingText = (problem ?: hint)?.let { { Text(it, minLines = 2) } }, // as high as the hint, or the dialog would jump
                    isError = problem != null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    onKeyboardAction = { start(typed) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = MaterialTheme.shapes.large,
                )
                if (hint != null) {
                    Box(Modifier.padding(top = 8.dp).height(10.dp)) { // keeps its place, or the dialog would jump
                        if (busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = "Copying the playlist" })
                    }
                }
                if (account) AccountPlaylists(!busy, ::start)
            }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
        confirmButton = { TextButton({ start(typed) }, enabled = typed.isNotEmpty() && !busy) { Text(confirm(typed)) } },
        properties = DialogProperties(dismissOnClickOutside = !busy), // a tap beside it would stop the copying
    )
}

/** The playlists of the user's YouTube account. A tap on one gives its link. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AccountPlaylists(enabled: Boolean, onLink: (String) -> Unit) {
    var lists by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            lists = Account.playlists()
        } catch (e: IOException) {
            problem = e.message
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text("From your YouTube Music", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        problem?.let { Text(it, Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, MaterialTheme.colorScheme.error) }
        if (lists == null && problem == null) {
            LoadingIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally).semantics { contentDescription = "Loading your playlists" })
        }
        val clear = ListItemDefaults.colors(containerColor = Color.Transparent, disabledContainerColor = Color.Transparent)
        lists?.forEach { (name, link) -> ListItem({ onLink(link) }, enabled = enabled, colors = clear) { Text(name) } }
    }
}

/** When the music stops by itself, or null. */
@Composable
fun sleepText(): String? {
    val end = SleepTimer.endsAt ?: return if (SleepTimer.afterSong) "Stops after this song" else null
    fun minutes() = ((end - SystemClock.elapsedRealtime()).coerceAtLeast(1) + 59_999) / 60_000
    val left by produceState(minutes(), end) {
        while (true) {
            value = minutes()
            delay(1000)
        }
    }
    return "Stops in $left min"
}

/** The choices of the sleep timer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepSheet(onClose: () -> Unit) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onClose, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 16.dp)) {
            Text("Sleep timer", Modifier.padding(horizontal = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized)
            Text(sleepText() ?: "Stop the music after", Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            val choice = @Composable { text: String, choose: () -> Unit ->
                ListItem(
                    onClick = {
                        choose()
                        scope.launch { sheet.hide() }.invokeOnCompletion { onClose() }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                ) { Text(text) }
            }
            listOf(15, 30, 45, 60).forEach { choice("$it minutes") { SleepTimer.start(it) } }
            choice("This song", SleepTimer::stopAfterSong)
            if (SleepTimer.endsAt != null || SleepTimer.afterSong) choice("Turn off", SleepTimer::cancel)
        }
    }
}

/** All settings, in groups. */
@Composable
fun SettingsPage(padding: PaddingValues) {
    val context = LocalContext.current
    Column(Modifier.semantics { paneTitle = "Settings" }) {
        PageTitle("Settings")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding()), Arrangement.spacedBy(24.dp)) {
            SettingGroup("Look") {
                SettingChoice(R.drawable.palette, "Theme", ThemeChoice.entries, themeChoice(), ThemeChoice::label) { chooseTheme(context, it) }
            }
            SettingGroup("Accounts") {
                if (Account.signedIn) {
                    SettingRow(R.drawable.person, "YouTube account", "You are signed in") { TextButton(Account::signOut) { Text("Sign out") } }
                } else {
                    SettingRow(R.drawable.person, "YouTube account", "YouTube does not allow other apps to use your account. In the worst case it could block it.") {
                        // one page, also after two quick taps
                        FilledTonalButton({ context.startActivity(Intent(context, SignInActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)) }) { Text("Sign in") }
                    }
                }
                DiscordSetting()
            }
            SettingGroup("Privacy") {
                SettingRow(R.drawable.history, "Played songs", "Kept only on this phone, for the suggestions on Home and Search") {
                    TextButton(Played::clear, enabled = Played.songs.isNotEmpty()) { Text("Clear") }
                }
                SettingRow(R.drawable.lyrics, "Lyrics", "When you open the lyrics of a song, its title and artist are sent to lrc.red and lrclib.net")
            }
        }
    }
}

/** Settings that belong together, on one card. */
@Composable
fun SettingGroup(title: String, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, Modifier.semantics { heading() }, MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.extraLarge, MaterialTheme.colorScheme.surfaceContainer) { Column(content = content) }
}

/** One setting with a few answers, of which one is chosen. */
@Composable
fun <T> SettingChoice(icon: Int, title: String, choices: List<T>, chosen: T, label: (T) -> String, choose: (T) -> Unit) {
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title)
    }
    FlowRow(
        Modifier.padding(16.dp).fillMaxWidth(),
        Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        Arrangement.spacedBy(4.dp),
    ) {
        choices.forEach {
            ToggleButton(
                checked = chosen == it,
                onCheckedChange = { _ -> choose(it) },
                // equal parts of the line; large text wraps instead
                modifier = (if (largeText()) Modifier else Modifier.weight(1f)).semantics { role = Role.RadioButton },
                // the chosen one keeps its shape, as a full pill it does not fit to the others
                shapes = when (it) {
                    choices.first() -> ButtonGroupDefaults.connectedLeadingButtonShapes(checkedShape = ButtonGroupDefaults.connectedLeadingButtonShape)
                    choices.last() -> ButtonGroupDefaults.connectedTrailingButtonShapes(checkedShape = ButtonGroupDefaults.connectedTrailingButtonShape)
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes(checkedShape = ShapeDefaults.Small)
                },
                colors = ToggleButtonDefaults.colors(MaterialTheme.colorScheme.surfaceContainerHighest), // the usual one hardly shows on a black page
                contentPadding = PaddingValues(if (largeText()) 16.dp else 4.dp, 8.dp), // a third of the line is narrow for the words
            ) { Text(label(it), maxLines = 1) }
        }
    }
}

/** One setting with its control at the end, or only something to know. */
@Composable
fun SettingRow(icon: Int, title: String, text: String, modifier: Modifier = Modifier, control: (@Composable () -> Unit)? = null) = ListItem(
    modifier = modifier,
    leadingContent = if (largeText()) null else { { Icon(painterResource(icon), null) } }, // the words need the room
    supportingContent = { Text(text) },
    trailingContent = control,
    verticalAlignment = Alignment.CenterVertically,
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
) { Text(title) }
