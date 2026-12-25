package app.yunaplayer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/** What Discord shows under the user's name in the list of members. [type] is Discord's number for it. */
enum class DiscordLine(val label: String, val type: Int) { APP("YunaPlayer", 0), TITLE("Song", 2), ARTIST("Artist", 1) }

/**
 * Shows the playing song on the user's Discord profile. The user allows that on Discord's own page, so YunaPlayer never
 * sees their password, and what it gets can't read or write messages. Everything here is for the main thread.
 */
object Discord {
    private const val APP = BuildConfig.DISCORD_APP // the Application ID of YunaPlayer's entry on discord.com/developers
    private const val RETURN = "yunaplayer://discord-auth" // must be the redirect that is set on discord.com/developers, and match the manifest
    private const val AGENT = "DiscordBot (https://square.github.io/okhttp, ${OkHttp.VERSION})" // Discord may block any other form

    /** [access] works until [expires], [refresh] gets the next login, once. */
    data class Login(val access: String, val refresh: String, val expires: Long)

    /** [start] is the time of day at which the song would have begun if it had played without a break. */
    internal data class Playing(val song: Song, val start: Long)

    /** Discord does not accept the login, as opposed to a bad connection. */
    private class Refused(message: String) : IOException(message)

    private val scope = MainScope()
    private val login = MutableStateFlow<Login?>(null)
    private val covers = HashMap<String, String>()
    private var http = lazy { OkHttpClient() }
    private var file: File? = null

    /** The connection's name at Discord and the server that can go on with it after the network was lost. */
    private var session: Pair<String, String>? = null
    private var last: Any = JSONObject.NULL // the number of Discord's last message

    /** What the user has chosen in Discord. Every song has to say it again, or it would end Invisible and Do Not Disturb. */
    private val status = MutableStateFlow("online")

    internal val line = MutableStateFlow(DiscordLine.TITLE)

    /** Why no songs are shown, for the user. */
    var problem by mutableStateOf<String?>(null)
        private set

    /** Null while the user does not want songs to be shown. */
    fun login(context: Context): StateFlow<Login?> {
        if (file == null) {
            val saved = settings(context).getString("discord_line", null)
            DiscordLine.entries.find { it.name == saved }?.let { line.value = it }
            open(File(context.noBackupFilesDir, "discord.json"))
        }
        return login
    }

    fun chooseLine(context: Context, choice: DiscordLine) {
        line.value = choice
        settings(context).edit { putString("discord_line", choice.name) }
    }

    internal fun open(file: File, http: Lazy<OkHttpClient> = this.http) {
        this.file = file
        this.http = http
        login.value = read()?.takeIf { it.has("access") }?.let { Login(it.getString("access"), it.getString("refresh"), it.getLong("expires")) }
    }

    fun signIn(context: Context) {
        if (System.currentTimeMillis() - file!!.lastModified() in 0..2_000) return // one page, also after two quick taps
        val browser = read()?.optBoolean("app") == true // the Discord app has not answered, so it is the browser's turn
        val page = try {
            loginPage(!browser)
        } catch (e: IOException) { // the storage is full
            problem = "Discord's page could not be opened: ${e.message}"
            return
        }
        // the Discord app first, because the user is already signed in there. It does not react to the web address
        for (address in listOf(page.replace("https://discord.com", "discord://action"), page).drop(if (browser) 1 else 0)) {
            try {
                return context.startActivity(Intent(Intent.ACTION_VIEW, address.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: ActivityNotFoundException) {
                continue
            }
        }
        problem = "There is no browser to open Discord's page"
    }

    /** Discord's page, where the user allows YunaPlayer to show songs. [app] says if the Discord app is asked to open it. */
    internal fun loginPage(app: Boolean): String {
        problem = null
        // a question without an answer is asked again, because its page may still be open
        val question = read()?.takeIf { it.has("state") } ?: JSONObject().put("verifier", random()).put("state", random())
        // in the file, because Android may close YunaPlayer while the user is on Discord's page
        file!!.writeText(question.put("app", app).toString())
        val challenge = base64(MessageDigest.getInstance("SHA-256").digest(question.getString("verifier").toByteArray()))
        return "https://discord.com/oauth2/authorize?client_id=$APP&response_type=code&redirect_uri=${URLEncoder.encode(RETURN, "UTF-8")}" +
            "&scope=openid%20sdk.social_layer_presence&state=${question.getString("state")}&code_challenge_method=S256&code_challenge=$challenge"
    }

    fun finishSignIn(context: Context, answer: Uri) {
        login(context)
        if (!answer.isHierarchical) return
        scope.launch { finishSignIn(answer.getQueryParameter("state"), answer.getQueryParameter("code"), answer.getQueryParameter("error")) }
    }

    /** Any app on the phone can send an answer, but only the one to our own question has the right [state]. */
    internal suspend fun finishSignIn(state: String?, code: String?, error: String? = null) {
        val asked = read()?.takeIf { it.has("state") && it.getString("state") == state } ?: return
        keep(null) // the question is answered, and a code works only once
        if (code == null) {
            if (error != "access_denied") problem = "Discord did not connect: $error" // otherwise the user just said no
            return
        }
        runCatching {
            keep(ask("grant_type" to "authorization_code", "code" to code, "redirect_uri" to RETURN, "code_verifier" to asked.getString("verifier")))
        }.onFailure { problem = "Discord did not connect: ${why(it)}" }
    }

    fun signOut() {
        val old = login.value ?: return
        problem = null
        keep(null)
        scope.launch(Dispatchers.IO) {
            try {
                post("oauth2/token/revoke", form("token" to old.refresh)) // takes YunaPlayer off the list of allowed apps at Discord
            } catch (e: IOException) {
                return@launch // the user can still do that there, and this phone has forgotten the login anyway
            }
        }
    }

    /** Shows what [player] plays for as long as the service lives. */
    @OptIn(UnstableApi::class)
    fun follow(service: LifecycleService, player: Player) {
        val playing = MutableStateFlow<Playing?>(null)
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val now = player.currentMediaItem?.takeUnless { Util.shouldShowPlayButton(player) }?.let {
                    Playing(it.toSong(), System.currentTimeMillis() - player.currentPosition)
                }
                val shown = playing.value
                // the start wobbles by milliseconds, more than that is a jump in the song or a wait for the network
                if (now?.song != shown?.song || now != null && shown != null && abs(now.start - shown.start) > 2_000) playing.value = now
            }
        })
        service.lifecycleScope.launch {
            combine(playing, login(service)) { playing, login -> playing != null && login != null }
                .distinctUntilChanged()
                .collectLatest { if (it) show(playing) else if (login.value != null) problem = null } // a lost connection is no problem in a pause
        }
    }

    /** Stays connected until it is cancelled or the login no longer works. Discord hides the song when the connection ends. */
    internal suspend fun show(playing: StateFlow<Playing?>) {
        var wait = 1_000L
        while (true) {
            val begin = System.nanoTime()
            try {
                var login = login.value ?: return
                if (login.expires < System.currentTimeMillis() + 86_400_000) login = renew(login) // a day early, as Discord advises
                try {
                    connect(login.access, playing)
                } catch (e: Refused) {
                    connect(renew(login).access, playing)
                }
            } catch (e: Exception) { // also if Discord sends something this does not understand
                currentCoroutineContext().ensureActive()
                if (e is Refused) {
                    problem = "Discord ended the login, please connect again"
                    return keep(null)
                }
                problem = "Not connected to Discord: ${why(e)}"
            }
            // Discord also closes the connection when it dislikes a song, so a short one proves nothing
            if (System.nanoTime() - begin > 120_000_000_000) wait = 1_000
            delay(wait)
            if (wait > 60_000) session = null // lost for two minutes, so it or its server may be gone
            wait = minOf(wait * 2, 120_000) // Discord allows 1000 connections a day
        }
    }

    /**
     * One connection, it always ends with an exception. https://docs.discord.com/developers/events/gateway
     * It goes on with the last [session] if there is one, because Discord keeps showing the song of a lost connection for minutes.
     */
    private suspend fun connect(access: String, playing: StateFlow<Playing?>) = coroutineScope {
        val old = session
        val messages = Channel<JSONObject>(Channel.UNLIMITED)
        val address = "${old?.second ?: "wss://gateway.discord.gg"}/?v=10&encoding=json"
        val socket = http.value.newWebSocket(Request.Builder().url(address).header("User-Agent", AGENT).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                messages.trySend(JSONObject(text))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                messages.close(if (code == 4004) Refused(reason) else IOException("$code $reason"))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                messages.close(IOException(why(t), t))
            }
        })
        fun send(op: Int, data: Any) = socket.send(JSONObject().put("op", op).put("d", data).toString())
        var ready = false
        var answered = true
        launch {
            delay(20_000)
            if (!ready) messages.close(IOException("no answer"))
        }
        try {
            for (message in messages) {
                if (!message.isNull("s")) last = message.getInt("s")
                when (message.getInt("op")) {
                    10 -> { // hello
                        session = null // if this can't go on with the old one, the next connection starts a new one
                        val data = JSONObject().put("token", "Bearer $access")
                        if (old == null) {
                            last = JSONObject.NULL
                            val self = JSONObject().put("os", "Android").put("browser", "YunaPlayer").put("device", "YunaPlayer")
                            send(2, data.put("intents", 0).put("properties", self))
                        } else {
                            send(6, data.put("session_id", old.first).put("seq", last))
                        }
                        val beat = message.getJSONObject("d").getLong("heartbeat_interval")
                        launch {
                            delay((beat * Math.random()).toLong())
                            while (answered) {
                                answered = false
                                send(1, last)
                                delay(beat)
                            }
                            messages.close(IOException("no answer"))
                        }
                    }
                    0 -> when (message.getString("t")) {
                        "READY", "RESUMED" -> {
                            session = old ?: message.getJSONObject("d").let { it.getString("session_id") to it.getString("resume_gateway_url") }
                            message.optJSONObject("d")?.optJSONObject("user_settings")?.let(::keepStatus)
                            ready = true
                            problem = null
                            launch {
                                combine(playing.filterNotNull(), status, line, ::Triple).conflate().collect { (playing, status, line) ->
                                    send(3, presence(playing, status, line, access))
                                    delay(5_000) // Discord allows 5 updates in 20 seconds; songs skipped in between are left out
                                }
                            }
                        }
                        "USER_SETTINGS_UPDATE" -> keepStatus(message.getJSONObject("d"))
                    }
                    1 -> send(1, last)
                    7, 9 -> throw IOException("new connection needed")
                    11 -> answered = true
                }
            }
        } finally {
            if (isActive) {
                socket.close(4000, null) // the next connection can go on
            } else if (socket.close(1000, null) && ready && answered) { // tells Discord to hide the song
                session = null // unless the connection was lost before, then the next one has to go on, or the old song would stay
            }
        }
    }

    private fun keepStatus(settings: JSONObject) {
        val new = settings.optString("status")
        if (new in listOf("online", "idle", "dnd", "invisible")) status.value = new
    }

    private suspend fun presence(playing: Playing, status: String, line: DiscordLine, access: String): JSONObject {
        val song = playing.song
        val activity = JSONObject()
            .put("name", "YunaPlayer")
            .put("type", 2) // "Listening to"
            .put("application_id", APP)
            .put("details", fit(song.title))
            .put("details_url", "https://music.youtube.com/watch?v=${song.id}")
            .put("status_display_type", line.type)
            .put("state", fit(song.artist))
            .put("timestamps", JSONObject().put("start", playing.start).put("end", playing.start + song.seconds * 1000))
            .put("assets", cover(song.cover, access)?.let { JSONObject().put("large_image", it) })
        return JSONObject()
            .put("activities", JSONArray().put(activity))
            .put("status", status)
            .put("since", 0) // not idle
            .put("afk", true) // or Discord thinks the user is reading here, and sends no notifications to the phone
    }

    /** Discord wants 2 to 128 characters. Counting bytes is on the safe side, and U+200E is invisible. */
    private fun fit(text: String) = if (text.isBlank()) null else {
        text.encodeToByteArray().take(128).toByteArray().decodeToString().trimEnd('\uFFFD').padEnd(2, '\u200E')
    }

    /** Discord only shows pictures from its own servers, so it has to fetch the cover first. Null if it can't. */
    private suspend fun cover(link: String, access: String) = if (link.isEmpty()) null else runCatching {
        covers.getOrPut(link) {
            val body = JSONObject().put("urls", JSONArray().put(link)).toString().toRequestBody("application/json".toMediaType())
            val answer = withTimeout(5_000) { post("applications/$APP/external-assets", body, access) }
            "mp:" + JSONArray(answer).getJSONObject(0).getString("external_asset_path")
        }
    }.onFailure { currentCoroutineContext().ensureActive() }.getOrNull()

    /** The old login stops working as soon as Discord sends the new one, so this must not end halfway. */
    private suspend fun renew(old: Login) = withContext(NonCancellable) {
        val new = ask("grant_type" to "refresh_token", "refresh_token" to old.refresh)
        if (login.value == old) keep(new) // unless the user has disconnected meanwhile
        new
    }

    private suspend fun ask(vararg form: Pair<String, String>): Login {
        val answer = JSONObject(post("oauth2/token", form(*form)))
        return Login(answer.getString("access_token"), answer.getString("refresh_token"), System.currentTimeMillis() + answer.getLong("expires_in") * 1000)
    }

    private fun form(vararg fields: Pair<String, String>) =
        FormBody.Builder().add("client_id", APP).apply { fields.forEach { (name, value) -> add(name, value) } }.build()

    private suspend fun post(path: String, body: RequestBody, access: String? = null): String = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder().url("https://discord.com/api/v10/$path").post(body).header("User-Agent", AGENT)
        if (access != null) request.header("Authorization", "Bearer $access")
        http.value.newCall(request.build()).execute().use {
            val answer = it.body!!.string()
            if ("invalid_grant" in answer) throw Refused("the login has expired")
            if (!it.isSuccessful) throw IOException("${it.code} ${answer.take(100)}")
            answer
        }
    }

    /** What went wrong, for the user. */
    private fun why(e: Throwable) = if (e is UnknownHostException) "no internet connection" else e.message ?: "$e"

    private fun keep(new: Login?) {
        login.value = new
        if (new == null) {
            file!!.delete()
            return
        }
        // written next to the old file first, because the old login no longer works if the battery dies halfway
        val copy = File("${file!!.path}.new")
        FileOutputStream(copy).use {
            it.write(JSONObject().put("access", new.access).put("refresh", new.refresh).put("expires", new.expires).toString().toByteArray())
            it.fd.sync()
        }
        if (!copy.renameTo(file!!)) throw IOException("the login could not be saved")
    }

    private fun read() = runCatching { JSONObject(file!!.readText()) }.getOrNull()

    private fun random() = base64(ByteArray(32).also(SecureRandom()::nextBytes))

    private fun base64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
