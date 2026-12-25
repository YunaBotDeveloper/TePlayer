package app.yunaplayer

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** An album, a single or an EP. [about] is its year, for the others also what it is. */
data class Album(val title: String, val artist: String, val about: String, val cover: String, val link: String)

/** [picture] is a wide one, or empty. [songs] are the most played ones, at most 100. The [albums] and [singles] are the newest, at most 10 of each. */
data class Artist(val name: String, val picture: String, val songs: List<Song>, val albums: List<Album>, val singles: List<Album>)

/**
 * The user's own YouTube account, for Premium sound and private playlists; everything else works without it. Makes the
 * requests of YouTube Music's web player, with the cookies that Google's sign-in page left behind. [radio], [home],
 * [suggestions], [artist] and [album] also work for guests.
 */
object Account {
    private const val MUSIC = "https://music.youtube.com"
    private const val MENU = "account/account_menu"
    private val PREMIUM = listOf(141, 774) // YouTube's numbers for 256 kbps, as AAC and as Opus
    private val web = OkHttpClient()
    private val signedWeb = web.newBuilder().followRedirects(false).build() // the cookies must not go anywhere else

    private class Session(val cookies: String, val userAgent: String)

    private var session by mutableStateOf<Session?>(null)
    private val premium = mutableStateSetOf<String>() // the songs that began in Premium quality when they were last played
    @Volatile private var givenUp: String? = null // the song whose Premium sound stopped working, until another one begins
    // what was asked for before, so that going back to a page does not ask again; only for the main thread
    private val artistIds = mutableMapOf<String, String>()
    private val artistNames = mutableMapOf<String, List<String>>()
    private val artists = mutableMapOf<String, Artist>()
    private val albums = mutableMapOf<Album, List<Song>>()
    private lateinit var solver: Solver
    private lateinit var file: File

    val signedIn get() = session != null

    fun open(context: Context) {
        if (::file.isInitialized) return
        File(context.dataDir, "app_webview").deleteRecursively() // Google's cookies, if the app was closed in the middle of a sign-in
        solver = Solver(context.applicationContext, web)
        file = File(context.noBackupFilesDir, "account") // whoever has this file can use the account, so no copy in the cloud
        val saved = if (file.exists()) file.readText().split("\n") else return
        if (saved.size != 2) return // the phone went off while saving it
        session = Session(saved[1], saved[0])
        prepare()
    }

    /** [cookies] of YouTube, from the browser [userAgent]. An IOException has a message for the user. */
    suspend fun signIn(cookies: String, userAgent: String) {
        val new = Session(cookies, userAgent)
        online { if (!isAccepted(new)) throw IOException("The sign-in did not work, please try again") }
        file.writeText("$userAgent\n$cookies")
        session = new
        prepare()
    }

    /** Gets YouTube's player ready, or the first song of the day would wait seconds for it. */
    private fun prepare() = thread {
        try {
            solver.player()
        } catch (e: Exception) {
            Log.w("YunaPlayer", "YouTube's player is not ready yet", e) // the first song tries again
        }
    }

    fun signOut() {
        file.delete()
        session = null
    }

    /** Whether the song plays in Premium quality, 256 kbps. */
    fun isPremium(song: String) = song in premium

    /**
     * The format of the song in Premium quality and a link to it, or null to play it like a guest. In the middle of a song
     * only the same file can go on, the one in the [format] it began in. So there it fails, rather than changing the quality.
     */
    fun audio(song: String, format: Int? = null): Pair<Int, String>? {
        if (format == null) {
            if (song == givenUp) return null
            givenUp = null
            premium -= song
        }
        if (session == null) return if (format == null) null else throw FileNotFoundException("signed out") // not worth a retry
        try {
            return premiumLink(song, if (format == null) PREMIUM else listOf(format))
        } catch (e: Exception) {
            if (format != null || Thread.currentThread().isInterrupted) throw IOException(e) // interrupted: the user skipped the song
            Log.w("YunaPlayer", "no Premium sound for $song", e)
            return null
        }
    }

    /** After an error in a song: true if it was in Premium quality and is worth another try without. */
    fun giveUp(song: String): Boolean {
        if (!premium.remove(song)) return false
        Log.w("YunaPlayer", "Premium sound stopped working for $song")
        givenUp = song
        return true
    }

    private fun premiumLink(song: String, accepted: List<Int>): Pair<Int, String> {
        val player = solver.player()
        val playback = JSONObject().put("contentPlaybackContext", JSONObject().put("signatureTimestamp", player.timestamp))
        val answer = ask("player", JSONObject().put("videoId", song).put("playbackContext", playback))
        val formats = find(answer, "adaptiveFormats").filter { "audio" in it.optString("mimeType") }
        val best = formats.filter { it.optInt("itag") in accepted }.maxByOrNull { it.optInt("averageBitrate") }
            ?: throw IOException("YouTube only offers ${formats.map { it.optInt("itag") }}")
        val link = solver.link(player, best)
        // Without Premium, YouTube only sends the start of these files. Ask for the last byte now, or the song stops halfway.
        val end = Request.Builder().url(link).header("User-Agent", YouTube.USER_AGENT)
            .header("Range", "bytes=${link.queryParameter("clen")!!.toLong() - 1}-").build()
        web.newCall(end).execute().use { if (it.code != 206) throw IOException("YouTube refused the link with error ${it.code}") }
        premium += song
        val format = best.getInt("itag")
        Log.i("YunaPlayer", "Premium sound for $song: format $format, ${best.optInt("averageBitrate") / 1000} kbps")
        return format to link.toString()
    }

    /** The names of the account's playlists, and links for [Library.addFromLink]. An IOException has a message for the user. */
    suspend fun playlists(): List<Pair<String, String>> = online {
        listOf("Liked music" to "$MUSIC/playlist?list=LM") +
            browse("FEmusic_liked_playlists", "gridRenderer", "musicTwoRowItemRenderer", session, ::toPlaylist).second
    }

    /** The name and songs of a playlist that a guest can't see. */
    fun playlist(id: String) = playlist(id, session)

    private fun playlist(id: String, session: Session? = this.session): Pair<String, List<Song>> {
        val (page, songs) = browse("VL$id", "musicPlaylistShelfRenderer", "musicResponsiveListItemRenderer", session, ::toSong)
        val name = find(page, "musicResponsiveHeaderRenderer").firstOrNull()?.text("title").orEmpty()
        return name.ifEmpty { "Playlist" } to songs.distinctBy { it.id }
    }

    /** About 50 songs that go with this one, it is often the first of them. Signed in, YouTube picks them for the account. */
    suspend fun radio(song: String): List<Song> = online {
        val page = ask("next", JSONObject().put("videoId", song).put("playlistId", "RDAMVM$song"))
        find(page, "playlistPanelRenderer").flatMap { find(it, "contents") }.mapNotNull(::toRadioSong)
    }

    /** The rows of songs on YouTube Music's start page. Signed in they are made for the account, for guests they are the hits of the country. */
    suspend fun home(): List<Shelf> = online {
        val shelves = toShelves(ask("browse", JSONObject().put("browseId", "FEmusic_home")))
        val songs = songs(shelves.flatMap { it.second }.distinct(), session).associateBy { it.id }
        shelves.map { (title, ids) -> Shelf(title, ids.mapNotNull(songs::get)) }.filter { it.songs.size >= 3 }
    }

    /** Everything about these songs. Many pages leave out how long they are. */
    private fun songs(ids: List<String>, session: Session?) =
        find(ask("music/get_queue", JSONObject().put("videoIds", JSONArray(ids)), session), "content").mapNotNull(::toRadioSong)

    /**
     * The names of everyone in a song's [Song.artist], for [artist]. YouTube has to tell whether "A & B" is one band or two
     * artists. Empty if it knows none of them. This and the pages are asked for like a guest, so that they do not show in the
     * account. An IOException has a message for the user.
     */
    suspend fun artists(names: String): List<String> {
        if (names in artistIds) return listOf(names)
        artistNames[names]?.let { return it }
        val found = online {
            searchArtists(names).ifEmpty { // it does not find little known ones together
                names.split(", ", " & ").takeIf { it.size > 1 }.orEmpty().take(5).flatMap(::searchArtists).distinctBy { it.first }
            }
        }
        artistIds += found
        return found.map { it.first }.also { artistNames[names] = it }
    }

    private fun searchArtists(names: String): List<Pair<String, String>> {
        val filter = "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D" // only artists, as the web player sends it
        return toArtistIds(ask("search", JSONObject().put("query", names).put("params", filter), null), names)
    }

    /** The page of an artist, or null if YouTube Music has none for this [name]. An IOException has a message for the user. */
    suspend fun artist(name: String): Artist? {
        artists[name]?.let { return it }
        val id = artistIds[artists(name).firstOrNull() ?: return null] ?: return null
        return online { artistPage(id) }.also { artists[name] = it }
    }

    private fun artistPage(id: String): Artist {
        val page = ask("browse", JSONObject().put("browseId", id), null)
        val top = find(page, "musicShelfRenderer").firstOrNull()
        val all = find(top?.opt("bottomEndpoint"), "browseEndpoint").firstOrNull()?.optString("browseId").orEmpty() // artists with few songs have no such list
        val songs = if (all.startsWith("VL")) {
            val list = find(ask("browse", JSONObject().put("browseId", all), null), "musicPlaylistShelfRenderer").firstOrNull()
            find(list, "musicResponsiveListItemRenderer").mapNotNull(::toSong)
        } else {
            val ids = find(top, "playlistItemData").map { it.optString("videoId") }.filter { it.isNotEmpty() }
            if (ids.isEmpty()) emptyList() else songs(ids, null)
        }
        return toArtist(page, songs.distinctBy { it.id })
    }

    /** The songs of an album. An IOException has a message for the user. */
    suspend fun album(album: Album): List<Song> = albums[album] ?: online {
        playlist(album.link.substringAfter("list="), null).second.ifEmpty { throw IOException("There are no songs in this album") }
    }.also { albums[album] = it }

    /** The name and page of the artist called [names], or of those whose names are in it. YouTube also finds similar artists. */
    internal fun toArtistIds(answer: JSONObject, names: String): List<Pair<String, String>> {
        val found = find(answer, "musicResponsiveListItemRenderer").mapNotNull { item ->
            val title = find(item, "musicResponsiveListItemFlexColumnRenderer").firstOrNull()?.text("text").orEmpty()
            val id = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
            if (title.isEmpty() || id.isEmpty()) null else title to id
        }
        found.find { it.first.equals(names, ignoreCase = true) }?.let { return listOf(names to it.second) }
        return found.filter { Regex("(^|, | & )${Regex.escape(it.first)}($|, | & )", RegexOption.IGNORE_CASE).containsMatchIn(names) }
            .distinctBy { it.first.lowercase() }.sortedBy { names.indexOf(it.first, ignoreCase = true) }
    }

    internal fun toArtist(page: JSONObject, songs: List<Song>): Artist {
        val header = page.optJSONObject("header")?.let { header -> header.keys().asSequence().firstOrNull()?.let(header::optJSONObject) } // its name differs between artists
        val name = header?.text("title").orEmpty()
        val pictures = find(header?.opt("thumbnail"), "thumbnails")
        val rows = find(page, "musicCarouselShelfRenderer").associate { shelf ->
            find(shelf.opt("header"), "title").firstOrNull()?.let { find(it, "runs") }.orEmpty().joinToString("") { it.optString("text") } to
                find(shelf.opt("contents"), "musicTwoRowItemRenderer").mapNotNull { toAlbum(it, name) }
        }
        return Artist(
            name,
            (pictures.find { it.optInt("width") >= 1000 } ?: pictures.lastOrNull())?.optString("url").orEmpty(),
            songs, rows["Albums"].orEmpty(), rows["Singles & EPs"].orEmpty(),
        )
    }

    /** Null for anything else than an album. */
    private fun toAlbum(item: JSONObject, artist: String): Album? {
        val id = find(item, "watchPlaylistEndpoint").firstOrNull()?.optString("playlistId").orEmpty()
        if (!id.startsWith("OLAK")) return null
        val cover = find(item.opt("thumbnailRenderer"), "thumbnails").lastOrNull()?.optString("url").orEmpty().small()
        return Album(item.text("title"), artist, item.text("subtitle"), cover, "$MUSIC/playlist?list=$id")
    }

    /** The title of each row and the ids of its songs. It leaves out playlists, albums and artists. */
    internal fun toShelves(page: JSONObject) = find(page, "musicCarouselShelfRenderer").map { shelf ->
        val ids = find(shelf, "contents").mapNotNull { item ->
            val id = find(item, "playlistItemData").firstOrNull()?.optString("videoId") // a line in a list, or else a large cover
                ?: item.optJSONObject("musicTwoRowItemRenderer")?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId")
            id?.ifEmpty { null }
        }
        find(shelf.opt("header"), "title").firstOrNull()?.let { find(it, "runs") }.orEmpty().joinToString("") { it.optString("text") } to ids.distinct()
    }

    /** Searches that begin like this text. Always asked like a guest, so that what is typed does not go to the account. */
    suspend fun suggestions(text: String): List<String> = online {
        toSuggestions(ask("music/get_search_suggestions", JSONObject().put("input", text), null))
    }

    internal fun toSuggestions(answer: JSONObject) = find(answer, "searchSuggestionRenderer").map { it.text("suggestion") }

    /** A page of YouTube Music, and what [read] makes of every [item] in its [shelf], also of those that it only loads while scrolling. */
    private fun <T : Any> browse(id: String, shelf: String, item: String, session: Session?, read: (JSONObject) -> T?): Pair<JSONObject, List<T>> {
        val page = ask("browse", JSONObject().put("browseId", id), session)
        val items = mutableListOf<T>() // not the JSON itself: that is 60 KB a song, too much for a phone with 4000 of them
        var part = find(page, shelf).firstOrNull()
        while (part != null) {
            items += find(part, item).mapNotNull(read)
            val next = find(part, "continuationCommand").firstOrNull()?.optString("token")
                ?: find(part, "nextContinuationData").firstOrNull()?.optString("continuation")
                ?: break
            val more = ask("browse", JSONObject().put("continuation", next), session)
            part = (find(more, "appendContinuationItemsAction") + find(more, "gridContinuation")).firstOrNull() ?: throw IOException(YouTube.CUT_OFF)
        }
        return page to items
    }

    /** Null for the button "New playlist", the liked music and the episodes for later. */
    internal fun toPlaylist(item: JSONObject): Pair<String, String>? {
        val id = find(item.opt("title"), "browseEndpoint").firstOrNull()?.optString("browseId").orEmpty()
        if (!id.startsWith("VL") || id == "VLLM" || id == "VLSE") return null
        return item.text("title") to "$MUSIC/playlist?list=${id.removePrefix("VL")}"
    }

    /** Null for a video that is gone. */
    internal fun toSong(item: JSONObject): Song? {
        val id = item.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
        val columns = find(item.opt("flexColumns"), "musicResponsiveListItemFlexColumnRenderer").map { it.text("text") }
        val length = find(item.opt("fixedColumns"), "musicResponsiveListItemFixedColumnRenderer").firstOrNull()?.text("text")
            ?: columns.getOrNull(2)?.takeIf { ":" in it }.orEmpty() // in a playlist with collaborators it is before the album
        val seconds = seconds(length)
        if (id.isEmpty() || seconds == 0L) return null
        val cover = find(item.opt("thumbnail"), "thumbnails").lastOrNull()?.optString("url").orEmpty()
        return Song(id, columns.getOrElse(0) { "" }, columns.getOrElse(1) { "" }, seconds, YouTube.cover(id, cover))
    }

    /** Null for a song that can't be played, and for anything else in the list. */
    internal fun toRadioSong(item: JSONObject): Song? {
        // a song that also has a video comes as both, the first is the one meant
        val song = (item.optJSONObject("playlistPanelVideoWrapperRenderer")?.optJSONObject("primaryRenderer") ?: item)
            .optJSONObject("playlistPanelVideoRenderer") ?: return null
        val id = song.optString("videoId")
        val seconds = seconds(song.text("lengthText"))
        if (id.isEmpty() || seconds == 0L || song.has("unplayableText")) return null
        val cover = find(song.opt("thumbnail"), "thumbnails").lastOrNull()?.optString("url").orEmpty()
        return Song(id, song.text("title"), song.text("shortBylineText"), seconds, YouTube.cover(id, cover))
    }

    private fun seconds(length: String) = length.split(":").fold(0L) { sum, part -> sum * 60 + (part.toLongOrNull() ?: 0) }

    private fun ask(path: String, body: JSONObject, session: Session? = this.session): JSONObject {
        // the web player changes its version every few days, YouTube accepts today's date in it
        val version = "1.${SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date())}.01.00"
        val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", version).put("hl", "en")
        body.put("context", JSONObject().put("client", client))
        val request = Request.Builder().url("$MUSIC/youtubei/v1/$path?prettyPrint=false").header("Origin", MUSIC)
            .header("User-Agent", session?.userAgent ?: YouTube.USER_AGENT)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
        if (session != null) {
            // shortcut: always the account's main channel, a second one ("brand account") needs its X-Goog-PageId
            request.header("Cookie", session.cookies).header("X-Goog-AuthUser", "0")
                .header("Authorization", sign(session.cookies, System.currentTimeMillis() / 1000))
        }
        val answer = signedWeb.newCall(request.build()).execute().use {
            if (it.code == 401) return@use null
            if (!it.isSuccessful) throw IOException("YouTube answered with error ${it.code}")
            try {
                JSONObject(it.body!!.string())
            } catch (e: JSONException) {
                throw IOException("YouTube's answer was not understood", e)
            }
        }
        // When a sign-in has ended, YouTube mostly answers like to a guest. That can also happen by mistake, so ask again.
        if (session != null && path != MENU && (answer == null || !isKnown(answer)) && !isAccepted(session)) {
            signOut()
            throw IOException("YouTube ended the sign-in, please sign in again")
        }
        return answer ?: if (path == MENU) JSONObject() else throw IOException("YouTube answered with error 401")
    }

    private fun isAccepted(session: Session) = find(ask(MENU, JSONObject(), session), "activeAccountHeaderRenderer").isNotEmpty()

    private fun isKnown(answer: JSONObject) =
        find(answer.opt("responseContext"), "params").none { it.optString("key") == "logged_in" && it.optString("value") == "0" }

    /** Proves that the request comes from the signed-in browser: the time, and a hash of it with one of the cookies. */
    internal fun sign(cookies: String, seconds: Long): String {
        val secret = Regex("__Secure-3PAPISID=([^;]+)").find(cookies)?.groupValues?.get(1)
            ?: throw IOException("The sign-in did not work, please try again")
        val hash = MessageDigest.getInstance("SHA-1").digest("$seconds $secret $MUSIC".toByteArray())
        return "SAPISIDHASH ${seconds}_" + hash.joinToString("") { "%02x".format(it) }
    }

    /** Every object called [name], however deep. YouTube moves things around more often than it renames them. */
    private fun find(json: Any?, name: String): List<JSONObject> = when (json) {
        is JSONArray -> (0 until json.length()).flatMap { find(json.opt(it), name) }
        is JSONObject -> json.keys().asSequence().toList().flatMap {
            val value = json.opt(it)
            when {
                it != name -> find(value, name)
                value is JSONArray -> (0 until value.length()).mapNotNull(value::optJSONObject)
                else -> listOfNotNull(value as? JSONObject)
            }
        }
        else -> emptyList()
    }

    private fun JSONObject.text(name: String) = find(opt(name), "runs").joinToString("") { it.optString("text") }
}
