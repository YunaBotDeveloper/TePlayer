package app.yunaplayer

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import kotlinx.coroutines.launch

// ends on a page without any content: YouTube's normal pages keep changing the cookies, and can lead to the Play Store
private const val SIGN_IN = "https://accounts.google.com/ServiceLogin?service=youtube&continue=" +
    "https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Ddesktop%26next%3D%252Frobots.txt"

/** Google's own sign-in page. The app never sees the password, it only keeps the cookies that the page leaves behind. */
class SignInActivity : ComponentActivity() {
    private var host by mutableStateOf("")

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (WebView.getCurrentWebViewPackage() == null) return end("Android System WebView is missing on this phone")
        Account.open(this)
        val page = createPage()
        onBackPressedDispatcher.addCallback { if (page.canGoBack()) page.goBack() else finish() }
        setContent {
            YunaPlayerTheme {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            // shows whose page asks for the password; the end of the address says that, so it must not be cut off
                            title = { Text(host, maxLines = 1, overflow = TextOverflow.StartEllipsis) },
                            actions = { TextButton(onClick = ::finish) { Text("Cancel") } },
                        )
                    },
                ) { AndroidView({ page }, Modifier.fillMaxSize().padding(it).consumeWindowInsets(it).imePadding(), onRelease = WebView::destroy) }
            }
        }
        CookieManager.getInstance().removeAllCookies { page.loadUrl(SIGN_IN) }
    }

    @SuppressLint("SetJavaScriptEnabled") // the page needs it
    private fun createPage() = WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme != "https"

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                host = url.toUri().host.orEmpty()
            }

            override fun onPageFinished(view: WebView, url: String) {
                val cookies = CookieManager.getInstance().getCookie("https://www.youtube.com").orEmpty()
                if (url.toUri().host !in listOf("www.youtube.com", "m.youtube.com") || "__Secure-3PAPISID=" !in cookies) return
                host = "Signing in…"
                view.visibility = View.INVISIBLE
                lifecycleScope.launch {
                    try {
                        Account.signIn(cookies, settings.userAgentString)
                        end("Signed in")
                    } catch (e: IOException) {
                        end(e.message)
                    }
                }
            }

            // without this, a crash of the page would take the music down with it
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail) = true.also { finish() }
        }
    }

    private fun end(message: String?) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    /** The account now is in [Account] and nowhere else. */
    override fun onDestroy() {
        super.onDestroy()
        if (WebView.getCurrentWebViewPackage() == null) return
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
    }
}
