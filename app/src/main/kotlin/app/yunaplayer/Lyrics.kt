package app.yunaplayer

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** [at] is when it is sung, in milliseconds, or null in all lines of lyrics without times. [text] is empty while nobody sings. [words] is empty when only the line has a time. */
data class LyricLine(val at: Long?, val text: String, val words: List<Word> = emptyList())

/** It is sung from [at], in milliseconds, and [end] is where it ends in the text of its line. The last one can be only the time at which the line is over. */
data class Word(val at: Long, val end: Int)

/** Lyrics from lrc.red, which knows when each word is sung, or else from lrclib.net. Both are free collections. They are told the title and the artist, and nothing about the user. */
object Lyrics {
    private val web = OkHttpClient()
    private val quick = web.newBuilder().callTimeout(4, TimeUnit.SECONDS).build() // there is still the other collection to ask
    private val known = mutableMapOf<String, List<LyricLine>>() // by the song's id, only for the main thread

    /** Empty if there are none. An IOException has a message for the user. */
    suspend fun of(song: Song): List<LyricLine> = known[song.id] ?: online { words(song).ifEmpty { find(song) } }.also { known[song.id] = it }

    /** Empty as well when lrc.red has only lines, or does not answer. */
    private fun words(song: Song): List<LyricLine> = try {
        val url = "https://lrc.red/search.json".toHttpUrl().newBuilder().addQueryParameter("q", "${plainTitle(song.title)} ${artists(song.artist).first()}").build()
        val found = quick.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) JSONObject(it.body?.string().orEmpty()).getJSONArray("hits") else JSONArray() }
        same(found, song).take(2).firstNotNullOfOrNull { id -> // the same recording can be there twice
            val lrc = "https://lrc.red/s".toHttpUrl().newBuilder().addPathSegment("$id.lrc").build()
            quick.newCall(Request.Builder().url(lrc).build()).execute().use { if (it.isSuccessful) it.body?.string() else null }
                ?.let { withoutBacking(timed(it)) }?.takeIf { lines -> lines.any { it.words.isNotEmpty() } }
        }.orEmpty()
    } catch (e: IOException) {
        if (Thread.interrupted()) throw InterruptedIOException() // the lyrics were closed
        emptyList()
    } catch (e: JSONException) {
        emptyList()
    }

    /** The ids of the recordings that are this song, the closest length first. Their search also finds remixes, live versions and songs of others. */
    internal fun same(found: JSONArray, song: Song): List<String> {
        fun off(hit: JSONObject) = abs(hit.optDouble("duration", Double.MAX_VALUE) - song.seconds)
        val title = plain(plainTitle(song.title))
        val artists = artists(song.artist).map(::plain)
        return List(found.length()) { found.getJSONObject(it) }
            .filter { hit -> off(hit) <= 3 && plain(plainTitle(hit.text("title"))) == title && artists(hit.text("artist")).any { plain(it) in artists } }
            .sortedBy(::off).map { it.getString("isrc") }
    }

    private fun artists(names: String) = names.split(", ", " & ")

    /** Only letters and digits, because the same name can be written with and without accents. */
    private fun plain(name: String) =
        Normalizer.normalize(name.lowercase().replace('đ', 'd'), Normalizer.Form.NFD).replace(Regex("[^\\p{L}\\p{N}]"), "").ifEmpty { name }

    /** Without lines like "(Ooh)" that begin while the one before is still sung: they would take the light from it. */
    internal fun withoutBacking(lines: List<LyricLine>) = lines.fold(emptyList<LyricLine>()) { kept, line ->
        val over = kept.lastOrNull()?.words?.lastOrNull()?.at
        if (line.text.startsWith("(") && line.at != null && over != null && line.at < over) kept else kept + line
    }

    private fun find(song: Song): List<LyricLine> {
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", plainTitle(song.title))
            .addQueryParameter("artist_name", artists(song.artist).first()) // the others are often missing there
            .build()
        try {
            web.newCall(Request.Builder().url(url).build()).execute().use {
                if (!it.isSuccessful) throw IOException("The lyrics are not available right now, please try again later")
                return choose(JSONArray(it.body?.string().orEmpty()), song.seconds)
            }
        } catch (e: SocketTimeoutException) {
            throw IOException("The lyrics took too long to load, please try again", e)
        } catch (e: JSONException) {
            throw IOException("The lyrics could not be read", e)
        }
    }

    /** Without additions like "(feat. ...)" or "[Official Video]", which hide the song from the search. */
    internal fun plainTitle(title: String) =
        title.replace(Regex("\\s*[(\\[][^)\\]]*\\b(feat|ft|official|video|audio|lyrics?|remaster(ed)?)\\b[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "").ifBlank { title }

    /** Another length means another recording, whose times would be wrong. Lyrics with times win over closer ones without. */
    internal fun choose(found: JSONArray, seconds: Long): List<LyricLine> {
        fun off(song: JSONObject) = abs(song.optDouble("duration", Double.MAX_VALUE) - seconds)
        val near = List(found.length()) { found.getJSONObject(it) }.filter { off(it) <= 5 }.sortedBy(::off)
        return near.firstNotNullOfOrNull { timed(it.text("syncedLyrics")).ifEmpty { null } }
            ?: near.map { it.text("plainLyrics").trim() }.firstOrNull { it.isNotEmpty() }?.lines()?.map { LyricLine(null, it.trim()) }
            ?: emptyList()
    }

    private fun JSONObject.text(name: String) = if (isNull(name)) "" else getString(name) // optString makes "null" of it

    /** Reads lines like "[01:02.50] text". A line that is sung again can have several times, and there can be times of words within it, like "<01:02.50>". */
    internal fun timed(lrc: String): List<LyricLine> = lrc.lines().flatMap { line ->
        val times = Regex("^(\\s*\\[\\d+:\\d+([.:]\\d+)?])+").find(line)?.value.orEmpty()
        val marks = Regex("<$TIME>").findAll(line, times.length).toList()
        val text = StringBuilder()
        fun add(from: Int, to: Int) {
            val part = line.substring(from, to).replace(Regex("\\s+"), " ")
            text.append(if (text.isEmpty() || text.endsWith(' ')) part.trimStart() else part)
        }
        add(times.length, marks.firstOrNull()?.range?.first ?: line.length)
        val words = marks.mapIndexed { index, mark ->
            add(mark.range.last + 1, marks.getOrNull(index + 1)?.range?.first ?: line.length)
            Word(milliseconds(mark), text.trimEnd().length)
        }
        val starts = Regex(TIME).findAll(times).map(::milliseconds).toList()
        starts.map { LyricLine(it, text.trim().toString(), if (starts.size == 1) words else emptyList()) } // the words have the times of one of them only
    }.sortedBy { it.at }

    private const val TIME = "(\\d+):(\\d+)(?:[.:](\\d+))?"

    private fun milliseconds(time: MatchResult): Long {
        val (minutes, seconds, part) = time.destructured
        return (minutes.toLong() * 60 + seconds.toLong()) * 1000 + part.take(3).padEnd(3, '0').toLong()
    }
}

/** The line that is sung at this [position] in milliseconds, or -1 before the first one and without times. */
fun List<LyricLine>.lineAt(position: Long) = indexOfLast { it.at != null && it.at <= position }

/** How many characters of the line are sung at this [position] in milliseconds, with the word that is sung now. */
fun LyricLine.sung(position: Long) = words.lastOrNull { it.at <= position }?.end ?: 0
