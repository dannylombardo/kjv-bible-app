package app.kjvbible.audio

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import app.kjvbible.BibleApp
import app.kjvbible.MainActivity
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Plays chapters on Android. iOS and the desktop build have their own version of this file. */
class AudioEngine(private val context: Context) {
    var onPlaying: (Boolean) -> Unit = {}
    var onAdvanced: () -> Unit = {}
    var onEnded: () -> Unit = {}
    var onSkip: (Int) -> Unit = {}
    var onFailed: () -> Unit = {}

    private var connection: ListenableFuture<MediaController>? = null
    private var made: ExoPlayer? = null

    private val exo: ExoPlayer
        get() = made ?: ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // Pause when the headphones are pulled out.
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build().also { p ->
                p.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        // Buffering and the end of a chapter are not pauses.
                        if (isPlaying || !p.playWhenReady || p.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) onPlaying(isPlaying)
                    }

                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        if (!playWhenReady) onPlaying(false)
                    }

                    override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                            onAdvanced()
                            if (p.currentMediaItemIndex > 0) p.removeMediaItems(0, p.currentMediaItemIndex)
                        }
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) onEnded()
                    }

                    override fun onPlayerError(error: PlaybackException) = onFailed()
                })
                made = p
            }

    /** The player as the lock screen and headphones see it: next and previous move by chapter. */
    internal val remote: Player by lazy {
        object : ForwardingPlayer(exo) {
            private val skips = intArrayOf(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)

            override fun getAvailableCommands() = super.getAvailableCommands().buildUpon().addAll(*skips).build()
            override fun isCommandAvailable(command: Int) = command in skips || super.isCommandAvailable(command)
            override fun seekToNext() = onSkip(1)
            override fun seekToNextMediaItem() = onSkip(1)
            override fun seekToPrevious() = onSkip(-1)
            override fun seekToPreviousMediaItem() = onSkip(-1)
        }
    }

    val position: Double get() = (made?.currentPosition ?: 0L) / 1000.0

    fun load(track: Track, at: Double, speed: Float) {
        // Connecting starts the service that keeps reading while the screen is off.
        if (connection == null) {
            connection = MediaController.Builder(context, SessionToken(context, ComponentName(context, NarrationService::class.java))).buildAsync()
        }
        exo.setMediaItem(item(track), (at * 1000).toLong())
        exo.setPlaybackSpeed(speed)
        exo.prepare()
        exo.play()
    }

    /** What follows the current chapter without a gap. */
    fun setNext(track: Track) {
        val p = made ?: return
        if (p.mediaItemCount > p.currentMediaItemIndex + 1) p.removeMediaItems(p.currentMediaItemIndex + 1, p.mediaItemCount)
        p.addMediaItem(item(track))
    }

    fun play() {
        made?.play()
    }

    fun pause() {
        made?.pause()
    }

    fun seek(to: Double) {
        made?.seekTo((to * 1000).toLong())
    }

    fun setSpeed(value: Float) {
        made?.setPlaybackSpeed(value)
    }

    fun stop() {
        made?.stop()
        made?.clearMediaItems()
    }

    /** Drops the service, once the app has been closed and nothing is playing. */
    internal fun disconnect() {
        connection?.let { MediaController.releaseFuture(it) }
        connection = null
    }

    private fun item(track: Track) = MediaItem.Builder()
        .setMediaId(track.key.toString())
        .setUri(Uri.fromFile(track.file))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist("King James Bible").build())
        .build()
}

/** Keeps the reading going when the app is in the background, with controls on the lock screen. */
class NarrationService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        session = MediaSession.Builder(this, BibleApp.instance.narrator.engine.remote)
            .setSessionActivity(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    /** Swiping the app away stops the reading. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        BibleApp.instance.narrator.run {
            stop()
            engine.disconnect()
        }
        stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }
}

/** Saves a file from the web. Returns false if there is no such file; throws IOException if it can't be reached. */
internal fun download(url: String, to: File): Boolean {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 15_000
    c.readTimeout = 30_000
    val part = File(to.path + ".part")
    try {
        if (c.responseCode == 404) return false
        if (c.responseCode != 200) throw IOException("The server answered ${c.responseCode}")
        c.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
        if (!part.renameTo(to)) throw IOException("Could not save ${to.name}")
        return true
    } finally {
        part.delete()
        c.disconnect()
    }
}
