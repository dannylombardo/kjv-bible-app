package app.kjvbible.audio

import android.content.Context
import java.io.File
import java.io.IOException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionOptionKey
import platform.AVFAudio.AVAudioSessionInterruptionOptionShouldResume
import platform.AVFAudio.AVAudioSessionInterruptionTypeEnded
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionModeSpokenAudio
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionRouteChangeReasonOldDeviceUnavailable
import platform.AVFAudio.setActive
import platform.AVFoundation.AVAudioTimePitchAlgorithmTimeDomain
import platform.AVFoundation.AVPlayerActionAtItemEndAdvance
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVQueuePlayer
import platform.AVFoundation.actionAtItemEnd
import platform.AVFoundation.audioTimePitchAlgorithm
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.rate
import platform.AVFoundation.seekToTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.CoreMedia.kCMTimeZero
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.dataTaskWithURL
import platform.Foundation.writeToFile
import platform.MediaPlayer.MPChangePlaybackPositionCommandEvent
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyPlaybackDuration
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait

/** Plays chapters on iPhone and iPad, also while the screen is locked (UIBackgroundModes in project.yml). */
@OptIn(ExperimentalForeignApi::class)
class AudioEngine(@Suppress("UNUSED_PARAMETER") context: Context) {
    var onPlaying: (Boolean) -> Unit = {}
    var onAdvanced: () -> Unit = {}
    var onEnded: () -> Unit = {}
    var onSkip: (Int) -> Unit = {}
    var onFailed: () -> Unit = {}

    private val player by lazy { AVQueuePlayer().apply { actionAtItemEnd = AVPlayerActionAtItemEndAdvance } }
    private var speed = 1f
    private var wanted = false
    private var now: Pair<AVPlayerItem, Track>? = null
    private var next: Pair<AVPlayerItem, Track>? = null
    private var listening = false

    val position: Double get() = if (now == null) 0.0 else CMTimeGetSeconds(player.currentTime()).takeIf { it >= 0 } ?: 0.0

    fun load(track: Track, at: Double, speed: Float) {
        listen()
        AVAudioSession.sharedInstance().run {
            setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeSpokenAudio, 0u, null)
            setActive(true, null)
        }
        this.speed = speed
        player.removeAllItems()
        next = null
        val item = item(track)
        now = item to track
        player.insertItem(item, null)
        if (at > 0) seek(at)
        play()
    }

    /** What follows the current chapter without a gap. */
    fun setNext(track: Track) {
        next?.let { player.removeItem(it.first) }
        val item = item(track)
        next = item to track
        player.insertItem(item, now?.first)
    }

    fun play() {
        if (now == null) return
        wanted = true
        player.rate = speed
        show()
        onPlaying(true)
    }

    fun pause() {
        wanted = false
        player.pause()
        show()
        onPlaying(false)
    }

    fun seek(to: Double) {
        player.seekToTime(CMTimeMakeWithSeconds(to, 1000), kCMTimeZero.readValue(), kCMTimeZero.readValue()) { _ -> show() }
    }

    fun setSpeed(value: Float) {
        speed = value
        if (wanted) player.rate = value
        show()
    }

    fun stop() {
        if (now == null) return
        wanted = false
        player.pause()
        player.removeAllItems()
        now = null
        next = null
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = null
    }

    private fun item(track: Track) = AVPlayerItem(uRL = NSURL.fileURLWithPath(track.file.path)).apply {
        // Made for speech: keeps the voice natural at 1.5 and 2 times the speed.
        audioTimePitchAlgorithm = AVAudioTimePitchAlgorithmTimeDomain
    }

    // Compared with == because Kotlin may wrap the same Objective-C object anew when iOS hands it over.
    private fun ended(item: AVPlayerItem?) {
        if (item == null || item != now?.first) return
        val following = next
        if (following != null) {
            now = following
            next = null
            player.rate = speed
            onAdvanced()
            show()
        } else {
            now = null
            onEnded()
        }
    }

    /** What the lock screen shows. */
    private fun show() {
        val track = now ?: return
        val length = CMTimeGetSeconds(track.first.duration)
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = buildMap<Any?, Any> {
            put(MPMediaItemPropertyTitle, track.second.title)
            put(MPMediaItemPropertyArtist, "King James Bible")
            if (length > 0) put(MPMediaItemPropertyPlaybackDuration, length)
            put(MPNowPlayingInfoPropertyElapsedPlaybackTime, position)
            put(MPNowPlayingInfoPropertyPlaybackRate, if (wanted) speed.toDouble() else 0.0)
        }
    }

    private fun listen() {
        if (listening) return
        listening = true
        val center = NSNotificationCenter.defaultCenter
        val main = NSOperationQueue.mainQueue
        center.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, null, main) { n -> ended(n?.`object` as? AVPlayerItem) }
        center.addObserverForName(AVPlayerItemFailedToPlayToEndTimeNotification, null, main) { n ->
            if (n?.`object` == now?.first) onFailed()
        }
        // A phone call pauses the reading, and it carries on afterwards.
        center.addObserverForName(AVAudioSessionInterruptionNotification, null, main) { n ->
            val info = n?.userInfo
            val type = (info?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedLongValue
            val options = (info?.get(AVAudioSessionInterruptionOptionKey) as? NSNumber)?.unsignedLongValue ?: 0uL
            if (type != AVAudioSessionInterruptionTypeEnded) {
                if (wanted) {
                    pause()
                    interrupted = true
                }
            } else if (interrupted) {
                interrupted = false
                if (options and AVAudioSessionInterruptionOptionShouldResume != 0uL) play()
            }
        }
        // Pause when the headphones are pulled out.
        center.addObserverForName(AVAudioSessionRouteChangeNotification, null, main) { n ->
            val reason = (n?.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.unsignedLongValue
            if (reason == AVAudioSessionRouteChangeReasonOldDeviceUnavailable && wanted) pause()
        }
        MPRemoteCommandCenter.sharedCommandCenter().run {
            playCommand.addTargetWithHandler { play(); MPRemoteCommandHandlerStatusSuccess }
            pauseCommand.addTargetWithHandler { pause(); MPRemoteCommandHandlerStatusSuccess }
            togglePlayPauseCommand.addTargetWithHandler { if (wanted) pause() else play(); MPRemoteCommandHandlerStatusSuccess }
            nextTrackCommand.addTargetWithHandler { onSkip(1); MPRemoteCommandHandlerStatusSuccess }
            previousTrackCommand.addTargetWithHandler { onSkip(-1); MPRemoteCommandHandlerStatusSuccess }
            changePlaybackPositionCommand.addTargetWithHandler { e ->
                (e as? MPChangePlaybackPositionCommandEvent)?.let { seek(it.positionTime) }
                MPRemoteCommandHandlerStatusSuccess
            }
        }
    }

    private var interrupted = false
}

/** Saves a file from the web. Returns false if there is no such file; throws IOException if it can't be reached. */
internal fun download(url: String, to: File): Boolean {
    val done = dispatch_semaphore_create(0)
    var data: NSData? = null
    var status = 0L
    var problem: String? = null
    NSURLSession.sharedSession.dataTaskWithURL(NSURL(string = url)) { body, response, error ->
        data = body
        status = (response as? NSHTTPURLResponse)?.statusCode ?: 0L
        problem = error?.localizedDescription
        dispatch_semaphore_signal(done)
    }.resume()
    dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
    if (status == 404L) return false
    val body = data
    if (problem != null || status != 200L || body == null) throw IOException(problem ?: "The server answered $status")
    if (!body.writeToFile(to.path, atomically = true)) throw IOException("Could not save ${to.name}")
    return true
}
