package fm.grid.radio

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import androidx.media3.extractor.metadata.icy.IcyInfo
import org.json.JSONObject
import kotlin.math.min

/**
 * Plays one station at a time and keeps it playing.
 *
 * - Tries the station's stream URLs in order until one plays.
 * - Once a stream plays, a dropped connection is retried in place (the player
 *   keeps "buffering" meanwhile) for up to [GIVE_UP_MS], so short dead zones,
 *   tunnels and lifts don't stop the radio.
 * - When the phone switches networks (Wi-Fi to mobile data or back), the old
 *   connection belongs to the network that is gone: reconnect at once on the new one.
 * - With no network at all, wait for one instead of failing.
 *
 * Wi-Fi and mobile data need nothing different otherwise: Android routes the
 * connection over whichever network is the default. The player holds a Wi-Fi
 * lock and a wake lock while playing so neither sleeps with the screen off.
 */
@OptIn(UnstableApi::class)
class RadioEngine(
    context: Context,
    val player: ExoPlayer,
    private val policy: RetryPolicy,
) {
    private val main = Handler(Looper.getMainLooper())
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    private var request: PlayRequest? = null
    private var index = 0
    private var wantPlay = false
    private var waitingForNetwork = false
    private var reconnects = 0
    private var status = "stopped"
    private var lastTitle: String? = null
    private var currentNetwork: Network? = connectivity.activeNetwork

    private val watchdog = Runnable { onStreamFailed() }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = onNetworkAvailable(network)
        override fun onLost(network: Network) {
            if (network == currentNetwork) currentNetwork = null
        }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            policy.playing = isPlaying
            policy.stalledSince = SystemClock.elapsedRealtime()
            if (isPlaying && wantPlay) {
                main.removeCallbacks(watchdog)
                policy.established = true
                reconnects = 0
                setStatus("streaming")
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (!wantPlay) return
            if (state == Player.STATE_BUFFERING && policy.established && status == "streaming") {
                setStatus("buffering")
            } else if (state == Player.STATE_ENDED) {
                onStreamFailed() // a live stream never ends: the server closed the connection
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (wantPlay) onStreamFailed()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Another app took the audio for good, or the headphones were unplugged.
            if (!playWhenReady && wantPlay &&
                (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
            ) {
                markPaused()
            }
        }

        override fun onMetadata(metadata: Metadata) {
            val r = request ?: return
            for (i in 0 until metadata.length()) {
                val title = (metadata[i] as? IcyInfo)?.title?.trim()
                if (!title.isNullOrEmpty() && title != lastTitle) {
                    lastTitle = title
                    RadioHub.nowPlaying(r, title)
                }
            }
        }
    }

    init {
        player.addListener(listener)
        policy.onRetry = { main.post(::onRetrying) }
        connectivity.registerDefaultNetworkCallback(networkCallback, main)
    }

    fun play(r: PlayRequest) {
        request = r
        index = 0
        reconnects = 0
        lastTitle = null
        policy.established = false
        wantPlay = true
        connect()
    }

    /** Play again after a pause (notification, lock screen, headset button). */
    fun resume() {
        if (request == null || wantPlay) return
        wantPlay = true
        reconnects = 0
        // Live radio: start again from "now", not from where it was paused.
        connect()
    }

    fun pause() {
        if (request == null || !wantPlay) return
        player.pause()
        markPaused()
    }

    fun stop() {
        cancelTimers()
        wantPlay = false
        waitingForNetwork = false
        policy.established = false
        player.stop()
        player.clearMediaItems()
        val r = request
        request = null
        status = "stopped"
        if (r != null) RadioHub.publish(r, "stopped")
        RadioHub.publish(null, "stopped")
    }

    fun setVolume(v: Float) {
        player.volume = v
    }

    fun release() {
        cancelTimers()
        policy.onRetry = null
        try {
            connectivity.unregisterNetworkCallback(networkCallback)
        } catch (_: IllegalArgumentException) {
        }
        player.removeListener(listener)
    }

    /** What the notification and lock screen show: the song (if known) over the station name. */
    fun displayMetadata(m: MediaMetadata): MediaMetadata {
        val station = request?.title ?: return m
        val title = m.title?.toString()
        return if (!title.isNullOrBlank() && title != station) m.buildUpon().setArtist(station).build() else m
    }

    // ── Internals ──

    private fun connect() {
        cancelTimers()
        val r = request ?: return
        if (!wantPlay) return
        val stream = r.streams.getOrNull(index)
        if (stream == null) {
            fail()
            return
        }
        if (!isOnline()) {
            player.stop() // don't keep playing what's left of another station
            waitingForNetwork = true
            setStatus("waiting")
            return
        }
        waitingForNetwork = false
        policy.stalledSince = SystemClock.elapsedRealtime()
        player.setMediaItem(mediaItem(r, stream))
        player.prepare()
        player.playWhenReady = true
        if (policy.established) {
            setStatus("reconnecting")
        } else {
            setStatus("connecting", JSONObject().put("attempt", index + 1).put("total", r.streams.size))
            main.postDelayed(watchdog, CONNECT_TIMEOUT_MS)
        }
    }

    /** The current attempt failed for good (error, end of stream or timeout). */
    private fun onStreamFailed() {
        if (!wantPlay) return
        cancelTimers()
        when {
            !isOnline() -> {
                // Nothing can connect right now: wait for a network rather than burn through the URLs.
                player.stop()
                waitingForNetwork = true
                setStatus("waiting")
            }
            policy.established && reconnects < MAX_RECONNECTS -> {
                reconnects++
                connect()
            }
            policy.established -> fail()
            else -> {
                index++ // never played: try the station's next URL
                connect()
            }
        }
    }

    /** The player is retrying a dropped connection by itself. */
    private fun onRetrying() {
        // Still playing from the buffer: the retry may well succeed before anyone notices.
        if (player.isPlaying) return
        if (wantPlay && policy.established) setStatus(if (isOnline()) "reconnecting" else "waiting")
    }

    private fun onNetworkAvailable(network: Network) {
        val previous = currentNetwork
        currentNetwork = network
        if (network == previous || !wantPlay || request == null) return
        // Back online, or moved to another network: connect over the new one now
        // instead of waiting for the old connection to time out.
        reconnects = 0
        connect()
    }

    private fun markPaused() {
        cancelTimers()
        wantPlay = false
        waitingForNetwork = false
        setStatus("paused")
    }

    private fun fail() {
        val r = request
        cancelTimers()
        wantPlay = false
        waitingForNetwork = false
        policy.established = false
        player.stop()
        player.clearMediaItems()
        status = "failed"
        if (r != null) RadioHub.publish(r, "failed")
        request = null
        RadioHub.publish(null, "failed")
    }

    private fun setStatus(s: String, extra: JSONObject? = null) {
        if (s == status && extra == null) return
        status = s
        RadioHub.publish(request, s, extra)
    }

    private fun cancelTimers() {
        main.removeCallbacks(watchdog)
    }

    private fun isOnline(): Boolean {
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun mediaItem(r: PlayRequest, stream: Stream): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(r.title)
            .setStation(r.title)
            .setArtist(r.artist.ifBlank { null })
            .setArtworkUri(r.artwork.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build()
        return MediaItem.Builder()
            .setUri(stream.url)
            .setMimeType(if (stream.hls) MimeTypes.APPLICATION_M3U8 else null)
            .setMediaMetadata(meta)
            .build()
    }

    /**
     * Retries failed loads. Before a stream has played, it gives up quickly so
     * the next URL gets its turn; once it has played, it keeps retrying (with
     * backoff) until the stream has been silent for [GIVE_UP_MS].
     * Called on the playback thread.
     */
    class RetryPolicy : DefaultLoadErrorHandlingPolicy() {
        @Volatile var established = false
        @Volatile var playing = false
        @Volatile var stalledSince = 0L
        @Volatile var onRetry: (() -> Unit)? = null

        override fun getMinimumLoadableRetryCount(dataType: Int) = Int.MAX_VALUE

        override fun getRetryDelayMsFor(info: LoadErrorInfo): Long {
            if (!established) {
                return if (info.errorCount <= 1) super.getRetryDelayMsFor(info) else C.TIME_UNSET
            }
            if (!playing && SystemClock.elapsedRealtime() - stalledSince > GIVE_UP_MS) return C.TIME_UNSET
            onRetry?.invoke()
            return min(info.errorCount * 1000L, 5000L)
        }
    }

    companion object {
        /** How long a URL may take to start playing before the next one is tried. */
        const val CONNECT_TIMEOUT_MS = 15_000L
        /** How long a station that was playing may stay silent before we give up. */
        const val GIVE_UP_MS = 5 * 60_000L
        const val MAX_RECONNECTS = 3
    }
}
