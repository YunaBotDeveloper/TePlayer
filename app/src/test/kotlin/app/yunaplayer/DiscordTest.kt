package app.yunaplayer

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout

/** Talks to a stand-in for Discord on this computer, never to the real one. */
class DiscordTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val limit: Timeout = Timeout.seconds(60)
    private val file by lazy { File(folder.root, "discord.json") }
    private val server = MockWebServer()
    private val messages = LinkedBlockingQueue<JSONObject>()
    private val forms = LinkedBlockingQueue<Map<String, String>>()
    private val goodbyes = LinkedBlockingQueue<Int>()
    private var accepted = setOf("Bearer old")
    private var remembers = true
    private var losses = 0
    private var earlyLosses = 0
    private var newStatus: String? = null
    private var busy = 0
    private var job: Job? = null
    private val hosts = LinkedBlockingQueue<String>()
    private val rain = Song("aaaaaaaaaaa", "Đêm Mưa \"live\"", "Nguyễn Văn Ánh", 211, "https://example.com/rain")
    private val moon = Song("bbbbbbbbbbb", "月 🌙", "Moon", 65, "")

    private val gateway = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("""{"op":10,"s":null,"t":null,"d":{"heartbeat_interval":2000}}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val message = JSONObject(text)
            messages += message
            when (message.getInt("op")) {
                1 -> webSocket.send("""{"op":11}""")
                2 -> if (message.getJSONObject("d").getString("token") in accepted) {
                    if (earlyLosses-- > 0) throw IOException("lost")
                    webSocket.send("""{"op":0,"s":1,"t":"READY","d":{"session_id":"x","resume_gateway_url":"wss://other.discord.gg","user_settings":{"status":"dnd"}}}""")
                    webSocket.send("""{"op":0,"s":2,"t":"SESSIONS_REPLACE","d":[]}""") // not every message has an object
                } else {
                    webSocket.close(4004, "Authentication failed.")
                }
                3 -> {
                    if (losses-- > 0) throw IOException("lost") // like a change from Wi-Fi to mobile data
                    newStatus?.let { webSocket.send("""{"op":0,"s":2,"t":"USER_SETTINGS_UPDATE","d":{"status":"$it"}}""") }
                    newStatus = null
                }
                6 -> webSocket.send(if (remembers) """{"op":0,"s":2,"t":"RESUMED","d":{}}""" else """{"op":9,"d":false}""")
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            goodbyes += code
            webSocket.close(1000, null)
        }
    }

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.requestUrl!!.encodedPath.substringAfterLast('/')) {
                "" -> MockResponse().withWebSocketUpgrade(gateway)
                "external-assets" -> MockResponse().setBody("""[{"url":"https://example.com/rain","external_asset_path":"external/rain"}]""")
                "token", "revoke" -> {
                    val form = "http://x/?${request.body.readUtf8()}".toHttpUrl()
                    forms += form.queryParameterNames.associateWith { form.queryParameter(it)!! }
                    if (busy-- > 0) {
                        MockResponse().setResponseCode(503)
                    } else {
                        MockResponse().setHeadersDelay(300, MILLISECONDS).setBody("""{"access_token":"new","refresh_token":"new2","expires_in":604800}""")
                    }
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
        val toServer = OkHttpClient.Builder().addInterceptor {
            hosts += it.request().url.host
            val here = server.url("/")
            it.proceed(it.request().newBuilder().url(it.request().url.newBuilder().scheme("http").host(here.host).port(here.port).build()).build())
        }.build()
        file.writeText("""{"access":"old","refresh":"old2","expires":${Long.MAX_VALUE}}""")
        Discord.open(file, lazyOf(toServer))
    }

    @After fun stop() {
        pause()
        Discord.line.value = DiscordLine.TITLE
        server.shutdown()
    }

    /** The next message with this number, past heartbeats and others. */
    private fun message(op: Int) = generateSequence { messages.poll(10, SECONDS) }.first { it.getInt("op") == op }.getJSONObject("d")

    private fun show(playing: MutableStateFlow<Discord.Playing?>) {
        job = CoroutineScope(Dispatchers.Default.limitedParallelism(1)).launch { Discord.show(playing) }
    }

    private fun pause() = runBlocking { job?.cancelAndJoin() }

    @Test fun showsTheSongUntilItStops() {
        val playing = MutableStateFlow<Discord.Playing?>(Discord.Playing(rain, 1_000_000))
        show(playing)
        assertEquals("Bearer old", message(2).getString("token"))
        val song = message(3).getJSONArray("activities").getJSONObject(0)
        assertEquals("Đêm Mưa \"live\"", song.getString("details"))
        assertEquals("Nguyễn Văn Ánh", song.getString("state"))
        assertEquals("mp:external/rain", song.getJSONObject("assets").getString("large_image"))
        assertEquals(1_211_000, song.getJSONObject("timestamps").getLong("end"))
        assertEquals("https://music.youtube.com/watch?v=aaaaaaaaaaa", song.getString("details_url"))
        assertEquals(2, song.getInt("status_display_type"))

        // skipping through songs only shows the last one
        playing.value = Discord.Playing(rain, 2_000_000)
        Thread.sleep(100)
        playing.value = Discord.Playing(moon, 3_000_000)
        assertEquals("月 🌙", message(3).getJSONArray("activities").getJSONObject(0).getString("details"))

        pause()
        assertEquals(1000, goodbyes.poll(10, SECONDS)) // this is what makes Discord hide the song
        assertNull(Discord.problem)
    }

    @Test fun goesOnAfterALostConnection() {
        losses = 2
        show(MutableStateFlow(Discord.Playing(moon, 0)))
        message(3)
        val again = message(6)
        assertEquals("x", again.getString("session_id"))
        assertEquals(2, again.getInt("seq"))
        assertEquals("other.discord.gg", hosts.last())
        message(3)

        remembers = false
        message(6)
        message(2) // Discord has forgotten the connection, so this is a new one
        message(3)
    }

    @Test fun goesOnWithALostConnectionAfterAPause() {
        losses = 1
        val playing = MutableStateFlow<Discord.Playing?>(Discord.Playing(moon, 0))
        show(playing)
        message(3)
        repeat(100) { if (Discord.problem == null) Thread.sleep(50) } // until the loss is noticed
        pause()
        show(playing)
        assertEquals("x", message(6).getString("session_id")) // a new one would leave the old song on the profile for minutes
        message(3)
        pause()
        show(playing)
        message(2) // this pause has ended the connection, so there is nothing to go on with
    }

    @Test fun keepsTheStatusChosenInDiscord() {
        newStatus = "invisible"
        show(MutableStateFlow(Discord.Playing(moon, 0)))
        assertEquals("dnd", message(3).getString("status"))
        assertEquals("invisible", message(3).getString("status"))
    }

    @Test fun changesTheLineUnderTheName() {
        show(MutableStateFlow(Discord.Playing(moon, 0)))
        message(3)
        Discord.line.value = DiscordLine.ARTIST
        assertEquals(1, message(3).getJSONArray("activities").getJSONObject(0).getInt("status_display_type"))
    }

    @Test fun fitsTextsToWhatDiscordTakes() {
        val playing = MutableStateFlow<Discord.Playing?>(Discord.Playing(Song("c", "7", "", 0, ""), 5_000))
        show(playing)
        val short = message(3).getJSONArray("activities").getJSONObject(0)
        assertEquals("7\u200E", short.getString("details"))
        assertFalse(short.has("state"))
        playing.value = Discord.Playing(Song("d", "x" + "月".repeat(60), "x".repeat(200), 1, ""), 0)
        val long = message(3).getJSONArray("activities").getJSONObject(0)
        assertEquals("x" + "月".repeat(42), long.getString("details")) // 127 bytes, not a broken 43rd one
        assertEquals("x".repeat(128), long.getString("state"))
    }

    @Test fun renewsARefusedLoginOnce() {
        accepted = setOf("Bearer new")
        earlyLosses = 1
        show(MutableStateFlow(Discord.Playing(moon, 0)))
        assertEquals("Bearer old", message(2).getString("token"))
        assertEquals("Bearer new", message(2).getString("token"))
        message(3)
        assertEquals("old2", forms.poll(10, SECONDS)!!["refresh_token"])
        assertNull(forms.poll()) // also not after the lost connection, because every renewal could lose the login
        assertEquals("new2", JSONObject(file.readText()).getString("refresh"))
    }

    @Test fun keepsTheLoginWhateverHappensWhileRenewingIt() {
        file.writeText("""{"access":"old","refresh":"old2","expires":0}""")
        Discord.open(file)
        busy = 1
        show(MutableStateFlow(Discord.Playing(moon, 0)))
        assertEquals("old2", forms.poll(10, SECONDS)!!["refresh_token"])
        assertEquals("old2", forms.poll(10, SECONDS)!!["refresh_token"]) // Discord was busy, so this is the second try
        pause() // before the answer is here. The old login has just stopped working
        assertEquals("new2", JSONObject(file.readText()).getString("refresh"))
    }

    @Test fun givesUpWhenDiscordKeepsRefusing() = runBlocking {
        accepted = emptySet()
        Discord.show(MutableStateFlow(Discord.Playing(moon, 0))) // returns, so it does not try for ever
        assertNotNull(Discord.problem)
        assertFalse(file.exists())
    }

    @Test fun signsInOnlyWithTheAnswerToItsOwnQuestion() = runBlocking {
        Discord.signOut()
        assertEquals("old2", forms.poll(10, SECONDS)!!["token"]) // Discord forgets the login, too
        val page = Discord.loginPage(true).toHttpUrl()
        Discord.loginPage(false) // pressed again, but the first page is still open
        Discord.finishSignIn("someone else's", "code")
        assertNull(forms.poll())
        Discord.finishSignIn(page.queryParameter("state"), "code")
        val form = forms.poll()!!
        assertEquals("code", form["code"])
        val proof = MessageDigest.getInstance("SHA-256").digest(form["code_verifier"]!!.toByteArray())
        assertEquals(page.queryParameter("code_challenge"), Base64.getUrlEncoder().withoutPadding().encodeToString(proof))
        assertEquals("new", JSONObject(file.readText()).getString("access"))

        Discord.finishSignIn(page.queryParameter("state"), "code") // the same answer again
        assertNull(forms.poll())

        Discord.finishSignIn(Discord.loginPage(true).toHttpUrl().queryParameter("state"), null, "access_denied") // the user said no
        assertNull(Discord.problem)
        Discord.finishSignIn(Discord.loginPage(true).toHttpUrl().queryParameter("state"), null, "invalid_scope")
        assertEquals("Discord did not connect: invalid_scope", Discord.problem)
    }
}
