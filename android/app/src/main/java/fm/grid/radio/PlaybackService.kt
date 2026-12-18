package fm.grid.radio

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Plays the radio in the background. Media3 shows the media notification and
 * lock-screen controls and keeps this service in the foreground while it plays.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var engine: RadioEngine

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("GRID.FM/1.0 (Android)")
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true) // stations often redirect http <-> https
        val policy = RadioEngine.RetryPolicy()
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http))
                    .setLoadErrorHandlingPolicy(policy)
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Wake lock + Wi-Fi lock while playing, so the stream survives the screen turning off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        engine = RadioEngine(this, player, policy)

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, SessionPlayer(player, engine))
            .setSessionActivity(openApp)
            .build()
        RadioHub.attach(engine)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiped away from recents: keep playing if the radio is on, otherwise go.
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        RadioHub.detach(engine)
        engine.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/**
 * The player as the notification, lock screen, headsets and cars see it.
 * Play/pause go through [RadioEngine] (live radio restarts "now" on resume),
 * and previous/next step through the page's station list.
 */
@OptIn(UnstableApi::class)
private class SessionPlayer(player: Player, private val engine: RadioEngine) : ForwardingPlayer(player) {
    private val wrapped = HashMap<Player.Listener, Player.Listener>()

    override fun getAvailableCommands(): Player.Commands = withSkip(super.getAvailableCommands())
    override fun isCommandAvailable(command: Int) = command in SKIP_COMMANDS || super.isCommandAvailable(command)

    override fun play() = engine.resume()
    override fun pause() = engine.pause()
    override fun setPlayWhenReady(playWhenReady: Boolean) = if (playWhenReady) engine.resume() else engine.pause()
    override fun stop() = engine.stop()
    override fun seekToNext() = RadioHub.command("next")
    override fun seekToNextMediaItem() = RadioHub.command("next")
    override fun seekToPrevious() = RadioHub.command("previous")
    override fun seekToPreviousMediaItem() = RadioHub.command("previous")
    override fun getMediaMetadata(): MediaMetadata = engine.displayMetadata(super.getMediaMetadata())

    // The session learns about command and metadata changes from listener
    // callbacks, so those carry the same adjustments as the getters above.
    override fun addListener(listener: Player.Listener) {
        val w = AdjustingListener(listener)
        wrapped[listener] = w
        super.addListener(w)
    }

    override fun removeListener(listener: Player.Listener) {
        wrapped.remove(listener)?.let { super.removeListener(it) }
    }

    private inner class AdjustingListener(private val inner: Player.Listener) : Player.Listener by inner {
        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) =
            inner.onAvailableCommandsChanged(withSkip(availableCommands))

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) =
            inner.onMediaMetadataChanged(engine.displayMetadata(mediaMetadata))
    }

    private companion object {
        val SKIP_COMMANDS = intArrayOf(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        )

        fun withSkip(c: Player.Commands): Player.Commands = c.buildUpon().addAll(*SKIP_COMMANDS).build()
    }
}
