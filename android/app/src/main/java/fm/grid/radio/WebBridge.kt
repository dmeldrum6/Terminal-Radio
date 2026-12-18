package fm.grid.radio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.widget.Toast

/**
 * `window.GridFMNative` in the page. JavaScript calls these on a background
 * thread; everything that touches the player or the UI is posted to the main thread.
 */
class WebBridge(private val activity: MainActivity) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun play(json: String) {
        val request = PlayRequest.parse(json) ?: return
        main.post { RadioHub.play(request) }
    }

    @JavascriptInterface
    fun stop() {
        main.post { RadioHub.stop() }
    }

    @JavascriptInterface
    fun setVolume(volume: Double) {
        main.post { RadioHub.setVolume(volume.toFloat()) }
    }

    @JavascriptInterface
    fun getState(): String = RadioHub.stateJson

    @JavascriptInterface
    fun copyText(text: String) {
        main.post {
            val clipboard = activity.getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.app_name), text))
            // Android 13+ confirms clipboard writes itself.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(activity, R.string.copied, Toast.LENGTH_SHORT).show()
            }
        }
    }

    @JavascriptInterface
    fun share(subject: String, text: String) {
        main.post {
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, text)
            activity.startActivity(Intent.createChooser(send, activity.getString(R.string.share_title)))
        }
    }
}
