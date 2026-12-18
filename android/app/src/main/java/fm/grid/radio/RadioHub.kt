package fm.grid.radio

import org.json.JSONArray
import org.json.JSONObject

/** One stream URL of a station, as the page lists them (tried in order). */
data class Stream(val url: String, val hls: Boolean)

/** A request from the page to play a station. */
class PlayRequest(
    /** The page's request number: echoed in every event so it can ignore stale ones. */
    val gen: Int,
    val streams: List<Stream>,
    val title: String,
    val artist: String,
    val artwork: String,
    /** The station as the page knows it, handed back when the page reloads. */
    val station: JSONObject?,
) {
    companion object {
        fun parse(json: String): PlayRequest? = try {
            val o = JSONObject(json)
            val arr = o.optJSONArray("streams") ?: JSONArray()
            val streams = (0 until arr.length()).mapNotNull { i ->
                val s = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = s.optString("url")
                if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                    Stream(url, s.optBoolean("hls"))
                } else null
            }
            PlayRequest(
                gen = o.getInt("gen"),
                streams = streams,
                title = o.optString("title").ifBlank { "Radio" },
                artist = o.optString("artist"),
                artwork = o.optString("artwork"),
                station = o.optJSONObject("station"),
            )
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Connects the page (through [WebBridge]) with the player in [PlaybackService].
 * Both live in the same process; every method here runs on the main thread,
 * except [stateJson], which the page may read from any thread.
 */
object RadioHub {
    /** Delivers events to the page, as the JSON text of an object. Set by [MainActivity]. */
    var eventSink: ((String) -> Unit)? = null

    private var engine: RadioEngine? = null
    private var pending: PlayRequest? = null

    var volume = 1f
        private set

    /** What is playing, for a page that (re)loads while the radio keeps going. */
    @Volatile
    var stateJson: String = "{}"
        private set

    fun play(request: PlayRequest) {
        val e = engine
        if (e != null) e.play(request) else pending = request // the service is still starting
    }

    fun stop() {
        pending = null
        engine?.stop()
    }

    fun setVolume(v: Float) {
        volume = v.coerceIn(0f, 1f)
        engine?.setVolume(volume)
    }

    internal fun attach(e: RadioEngine) {
        engine = e
        e.setVolume(volume)
        pending?.let { e.play(it) }
        pending = null
    }

    internal fun detach(e: RadioEngine) {
        if (engine === e) {
            engine = null
            stateJson = "{}"
        }
    }

    internal fun publish(request: PlayRequest?, status: String, extra: JSONObject? = null) {
        stateJson = if (request == null) "{}" else JSONObject()
            .put("gen", request.gen)
            .put("status", status)
            .put("station", request.station ?: JSONObject.NULL)
            .toString()
        if (request == null) return
        val ev = extra ?: JSONObject()
        ev.put("type", status).put("gen", request.gen)
        eventSink?.invoke(ev.toString())
    }

    /** Previous / next from the notification, lock screen or a headset: the page owns the station list. */
    internal fun command(action: String) {
        eventSink?.invoke(JSONObject().put("type", "command").put("action", action).toString())
    }

    /** The song now playing, when the station sends it (ICY "StreamTitle"). */
    internal fun nowPlaying(request: PlayRequest, title: String) {
        eventSink?.invoke(
            JSONObject().put("type", "title").put("gen", request.gen).put("title", title).toString()
        )
    }
}
