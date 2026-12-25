package app.yunaplayer

import android.content.Context
import androidx.javascriptengine.IsolateTerminatedException
import androidx.javascriptengine.JavaScriptSandbox
import com.google.common.util.concurrent.Uninterruptibles.getUninterruptibly
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.math.abs
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

private const val YOUTUBE = "https://www.youtube.com"
private const val DAY = 24 * 60 * 60 * 1000

/**
 * Unscrambles the links to Premium audio. YouTube changes how they are scrambled every few days, and only the code of its
 * web player can undo it, so this runs that code with yt-dlp's solver (assets/solver.js). It runs in Android's JavaScript
 * sandbox, out of reach of the network, the files and the account.
 */
class Solver(private val context: Context, private val web: OkHttpClient) {
    private val file = File(context.codeCacheDir, "player.js") // Android empties this folder when the app is updated, so a new solver starts fresh
    private var broken: Exception? = null

    /** YouTube's player, prepared for the solver. YouTube wants to know its [timestamp] before it gives out links for it. */
    class Player(val timestamp: Int, val script: String)

    /** The same one for a day, because downloading and preparing it takes seconds. */
    @Synchronized
    fun player(): Player {
        if (abs(System.currentTimeMillis() - file.lastModified()) > DAY) {
            broken?.let { throw IOException(it) }
            if (!JavaScriptSandbox.isSupported()) throw IOException("Android System WebView is missing or too old")
            val id = find("""player\\?/(\w+)""", get("$YOUTUBE/iframe_api"))
            val code = get("$YOUTUBE/s/player/$id/player_ias.vflset/en_US/base.js")
            val timestamp = find("""(?:signatureTimestamp|sts)\s*:\s*(\d{5})""", code)
            val prepared = run(
                "jsc.default({type: 'player', player: ${JSONObject.quote(code)}, requests: [], output_preprocessed: true}).preprocessed_player"
            )
            val new = File("${file.path}.new")
            new.writeText("//$timestamp\nvar prepared = ${JSONObject.quote(prepared)}; ''")
            if (!new.renameTo(file)) throw IOException("YouTube's player could not be saved")
        }
        val script = file.readText()
        return Player(script.substring(2, 7).toInt(), script)
    }

    /** The link to the audio that YouTube describes in [format], ready to use. */
    @Synchronized
    fun link(player: Player, format: JSONObject): HttpUrl {
        // a plain "url", or a "signatureCipher": s=<scrambled signature>&sp=<its name in the link>&url=<the link without it>
        val cipher = "$YOUTUBE/?${format.optString("signatureCipher")}".toHttpUrl()
        val link = (cipher.queryParameter("url") ?: format.getString("url")).toHttpUrl()
        val signature = cipher.queryParameter("s")
        val n = link.queryParameter("n")
        val solved = JSONObject(
            run(
                player.script,
                """
                JSON.stringify(Object.assign({}, ...jsc.default({type: 'preprocessed', preprocessed_player: prepared, requests: [
                    {type: 'sig', challenges: ${JSONArray(listOfNotNull(signature))}},
                    {type: 'n', challenges: ${JSONArray(listOfNotNull(n))}}
                ]}).responses.map(it => { if (it.type === 'error') throw it.error; return it.data; })))
                """,
            )
        )
        val ready = link.newBuilder()
        if (signature != null) ready.setQueryParameter(cipher.queryParameter("sp") ?: "signature", solved.getString(signature))
        if (n != null) ready.setQueryParameter("n", solved.getString(n))
        return ready.build()
    }

    /** The result of the last of these [scripts]. The sandbox is closed after every use, it takes about 200 MB. */
    private fun run(vararg scripts: String): String {
        broken?.let { throw IOException(it) }
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException() // the player went on to another song
        // from here on it can't be interrupted: a sandbox left alone while it starts would never close and block all others
        val starting = JavaScriptSandbox.createConnectedInstanceAsync(context)
        val sandbox = try {
            getUninterruptibly(starting, 10, SECONDS)
        } catch (e: Exception) {
            starting.addListener({ try { starting.get().close() } catch (_: ExecutionException) {} }, Runnable::run) // if it starts after all
            throw IOException(e)
        }
        try {
            val js = sandbox.createIsolate()
            val solver = context.assets.open("solver.js").bufferedReader().use { it.readText() }
            return listOf(solver, *scripts).map { getUninterruptibly(js.evaluateJavaScriptAsync(it), 60, SECONDS) }.last()
        } catch (e: ExecutionException) {
            // YouTube's player changed too much for the solver: don't download it again for every song.
            // The other reason is too little memory, which passes.
            if (e.cause !is IsolateTerminatedException) broken = e
            throw IOException(e)
        } finally {
            sandbox.close()
        }
    }

    private fun get(address: String) =
        web.newCall(Request.Builder().url(address).header("User-Agent", YouTube.USER_AGENT).build()).execute().use {
            if (!it.isSuccessful) throw IOException("YouTube answered with error ${it.code}")
            it.body!!.string()
        }

    private fun find(pattern: String, text: String) =
        Regex(pattern).find(text)?.groupValues?.get(1) ?: throw IOException("YouTube's player looks different, \"$pattern\" is not in it")
}
