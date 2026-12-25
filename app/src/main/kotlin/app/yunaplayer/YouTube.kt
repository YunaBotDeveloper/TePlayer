package app.yunaplayer

import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubePlaylistExtractor
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubePlaylistLinkHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory.MUSIC_SONGS
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/** Runs [block], which blocks on the network, outside the main thread. Cancelling breaks its connection. */
suspend fun <T> online(block: () -> T): T = try {
    runInterruptible(Dispatchers.IO) { block() }
} catch (e: IOException) {
    currentCoroutineContext().ensureActive() // it was cancelled, so this is not an error to show
    throw when (e) {
        is UnknownHostException -> IOException("No internet connection", e)
        is SocketTimeoutException -> IOException("YouTube took too long to answer, please try again", e)
        else -> e
    }
}

/** Finds songs and their audio on YouTube Music, without an account. Every call blocks on the network. */
object YouTube {
    internal const val CUT_OFF = "YouTube stopped partway through the playlist, please try again"
    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    init {
        NewPipe.init(Http, Localization.fromLocale(Locale.getDefault()))
    }

    /** The first page of results, about 20 songs. */
    fun search(query: String): List<Song> {
        val songs = ServiceList.YouTube.searchQHFactory.fromQuery(query, listOf(MUSIC_SONGS), "")
        val found = SearchInfo.getInfo(ServiceList.YouTube, songs)
        if (found.relatedItems.isEmpty()) found.errors.firstOrNull()?.let { throw it } // it failed, not "no songs found"
        return found.relatedItems.filterIsInstance<StreamInfoItem>().toSongs()
    }

    /** The name and all songs of a playlist or an album. An IOException has a message for the user. */
    fun playlist(link: String): Pair<String, List<Song>> {
        val id = Regex("[?&]list=([\\w-]+)").find(link)?.groupValues?.get(1) ?: throw IOException("This is not a link to a playlist")
        val (name, songs) = publicPlaylist(id)
            ?: if (Account.signedIn) Account.playlist(id) else throw IOException("This playlist does not exist, or it is private")
        if (songs.isEmpty()) throw IOException("There are no songs in this playlist")
        return name to songs
    }

    /** Null if YouTube does not show it to guests. Unlisted ones work too. */
    private fun publicPlaylist(id: String): Pair<String, List<Song>>? = try {
        // not PlaylistInfo.getInfo(link): it takes the playlists made by YouTube Music for endless mixes and repeats 25 songs
        val playlist = YoutubePlaylistExtractor(ServiceList.YouTube, YoutubePlaylistLinkHandlerFactory.getInstance().fromId(id))
        playlist.fetchPage()
        var page = playlist.initialPage
        val found = page.items.toMutableList()
        while (page.hasNextPage()) {
            page = playlist.getPage(page.nextPage)
            found += page.items
        }
        playlist.name.removePrefix("Album – ") to found.toSongs()
    } catch (e: ContentNotAvailableException) {
        null
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) { // YouTube answered something the library does not understand
        throw IOException(e.message, e)
    }

    /**
     * A link to the song's best audio. Links expire, and YouTube refuses about a quarter of them
     * partway through, so ask for a new one on every connection.
     */
    fun audioUrl(songUrl: String): String = try {
        StreamInfo.getInfo(ServiceList.YouTube, songUrl).audioStreams
            .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            .maxByOrNull { it.averageBitrate }?.content
            ?: throw FileNotFoundException("YouTube has no audio for this song")
    } catch (e: ContentNotAvailableException) {
        // YouTube says this when it refuses the network for a while, the song itself is fine
        if (Regex("content isn.t available|try again later").containsMatchIn(e.message.orEmpty())) throw IOException(e)
        throw FileNotFoundException(e.message) // the player retries any other IOException, but not this one
    } catch (e: ExtractionException) {
        throw IOException(e)
    }

    /** Leaves out live streams and deleted videos, they have no length. */
    private fun List<StreamInfoItem>.toSongs() = filter { it.duration > 0 }.map {
        val id = ServiceList.YouTube.streamLHFactory.getId(it.url)
        Song(id, it.name, it.uploaderName.orEmpty(), it.duration, cover(id, it.thumbnails.lastOrNull()?.url.orEmpty()))
    }.distinctBy { it.id }

    /** Playlists often have pictures of the video instead of a cover; mqdefault is the largest without black bars. */
    internal fun cover(id: String, url: String) = if ("i.ytimg.com" in url) "https://i.ytimg.com/vi/$id/mqdefault.jpg" else url.small()

    private object Http : Downloader() {
        private val client = OkHttpClient()

        override fun execute(request: Request): Response {
            val call = okhttp3.Request.Builder()
                .url(request.url())
                .method(request.httpMethod(), request.dataToSend()?.toRequestBody())
                .header("User-Agent", USER_AGENT)
            request.headers().forEach { (name, values) ->
                call.removeHeader(name)
                values.forEach { call.addHeader(name, it) }
            }
            client.newCall(call.build()).execute().use {
                if (it.code == 429 || it.code == 403) throw ReCaptchaException("YouTube is limiting this network, try again later", request.url())
                val body = it.body?.string().orEmpty()
                // every page of a playlist has this, also the last one; without it YouTube failed, and the list would silently end here
                if ("/browse?pretty" in request.url() && "onResponseReceivedActions" !in body) throw IOException(CUT_OFF)
                return Response(it.code, it.message, it.headers.toMultimap(), body, it.request.url.toString())
            }
        }
    }
}
