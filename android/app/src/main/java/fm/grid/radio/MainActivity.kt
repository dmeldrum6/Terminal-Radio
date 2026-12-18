package fm.grid.radio

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.webkit.WebViewAssetLoader
import com.google.common.util.concurrent.ListenableFuture

/**
 * Shows the web UI (the repository's index.html, bundled in the app) in a
 * WebView. Audio is played by [PlaybackService], not by the WebView, so it
 * keeps going in the background.
 */
class MainActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private var controller: ListenableFuture<MediaController>? = null
    private var eventSink: ((String) -> Unit)? = null

    // The page is served from a fixed https origin (not file://), so it gets
    // localStorage, a secure context and normal fetch() behaviour.
    private val assetLoader by lazy {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC // volume keys change the radio volume

        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            WebView.setWebContentsDebuggingEnabled(true) // chrome://inspect in debug builds
        }

        val bg = ContextCompat.getColor(this, R.color.bg)
        webView = WebView(this).apply {
            setBackgroundColor(bg)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true // favorites, votes, settings
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.setSupportZoom(false)
            addJavascriptInterface(WebBridge(this@MainActivity), "GridFMNative")
            webViewClient = Client()
        }

        // Draw behind the system bars, then pad the page out of them (and out of
        // the keyboard's way), so nothing hides under the status bar, the
        // gesture bar or a camera cutout.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val root = FrameLayout(this).apply { setBackgroundColor(ContextCompat.getColor(context, R.color.bg2)) }
        root.addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)

        val sink: (String) -> Unit = { json ->
            webView.evaluateJavascript("window.gridfmNative&&window.gridfmNative.onEvent($json)", null)
        }
        eventSink = sink
        RadioHub.eventSink = sink

        // Back closes the page's panels first; then the app goes to the
        // background (the radio keeps playing) instead of closing.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript("!!(window.gridfmBack&&window.gridfmBack())") { handled ->
                    if (handled != "true") moveTaskToBack(true)
                }
            }
        })

        webView.loadUrl(START_URL)
    }

    override fun onStart() {
        super.onStart()
        // Binding starts the playback service; Media3 keeps it running on its
        // own while the radio plays, after the app goes to the background.
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controller = MediaController.Builder(this, token).buildAsync()
    }

    override fun onStop() {
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onStop()
    }

    override fun onDestroy() {
        if (RadioHub.eventSink === eventSink) RadioHub.eventSink = null
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            assetLoader.shouldInterceptRequest(request.url)

        // Station homepages and other links open in the browser, not in the app.
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            if (url.host == WebViewAssetLoader.DEFAULT_DOMAIN) return false
            openExternally(url)
            return true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // The page crashed or was reclaimed: start over (the radio keeps playing).
            recreate()
            return true
        }
    }

    private fun openExternally(url: Uri) {
        if (url.scheme != "http" && url.scheme != "https") return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        val START_URL = "https://${WebViewAssetLoader.DEFAULT_DOMAIN}/assets/index.html"
    }
}
