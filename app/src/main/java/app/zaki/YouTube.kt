package app.zaki

import android.app.Activity
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import androidx.core.content.edit
import androidx.core.net.toUri
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private const val PACKAGE = "com.google.android.youtube"

class MediaAccess : NotificationListenerService()

class YouTube(private val context: Context) {
    private val listener = ComponentName(context, MediaAccess::class.java)
    val hasAccess get() = context.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(listener)

    private fun session(): MediaController? {
        if (!hasAccess) return null
        return try {
            context.getSystemService(MediaSessionManager::class.java).getActiveSessions(listener)
                .firstOrNull { it.packageName == PACKAGE && it.playbackInfo?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL }
        } catch (_: SecurityException) { null }
    }

    private var launchedVideo: Video? = null
    private var previousTitle: String? = null
    private var previousPosition = 0L
    private var playRequested = false

    private val MediaController.title get() = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
    private val MediaController.videoId: String?
        get() = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)?.takeIf(VIDEO_ID::matches)
            ?: launchedVideo?.takeIf { it.title == title }?.id

    fun observe(): Boolean {
        val media = session() ?: return false
        val state = media.playbackState ?: return false
        val playing = state.state == PlaybackState.STATE_PLAYING
        val id = media.videoId
        if (id != null && (playing || state.state == PlaybackState.STATE_PAUSED && id == savedId())) {
            context.settings.edit {
                putString(CONFIRMED, id)
                if (state.position >= 0) putInt(POSITION, (state.position / 1000).toInt())
                else if (id != savedId()) remove(POSITION)
                remove(REQUESTED)
            }
        }
        return playing
    }

    fun fallback(restart: Boolean) = ResumePlan.fallback(savedId(), position(), requestedId(), restart)

    private fun savedId() = context.settings.getString(CONFIRMED, null)?.takeIf(VIDEO_ID::matches)
    private fun requestedId() = context.settings.getString(REQUESTED, null)?.takeIf(VIDEO_ID::matches)
    private fun position() = context.settings.getInt(POSITION, 0).coerceAtLeast(0)

    fun pause(): Boolean {
        val media = session() ?: return false
        media.transportControls.pause()
        return true
    }

    fun resumeSession(restart: Boolean): Boolean {
        val media = session() ?: return false
        val state = media.playbackState ?: return false
        if (state.state !in setOf(PlaybackState.STATE_PAUSED, PlaybackState.STATE_PLAYING)) return false
        if (restart) {
            if (state.actions and PlaybackState.ACTION_SEEK_TO == 0L) return false
            media.transportControls.seekTo(0)
        }
        if (state.state == PlaybackState.STATE_PAUSED) media.transportControls.play()
        return true
    }

    fun launch(id: String? = null, seconds: Int = 0): Boolean {
        if (id != null) {
            val previous = session()
            previousTitle = previous?.title
            previousPosition = previous?.playbackState?.position ?: 0
            launchedVideo = launchedVideo?.takeIf { it.id == id }
            playRequested = false
        }
        val sent = Handoff.send(context, id, seconds)
        if (sent && id != null) context.settings.edit { putString(REQUESTED, id) }
        return sent
    }

    fun started(id: String?): Boolean {
        val media = session() ?: return false
        val state = media.playbackState ?: return false
        if (id != null) {
            val title = media.title
            if (media.videoId == null && title != null && matchesNewPlayback(title, previousTitle, state.position, previousPosition)) {
                launchedVideo = Video(id, title)
            }
            if (media.videoId != id) return false
            if (state.state == PlaybackState.STATE_PAUSED && !playRequested) {
                media.transportControls.play()
                playRequested = true
            }
        }
        return state.state == PlaybackState.STATE_PLAYING
    }

    private companion object {
        const val CONFIRMED = "confirmed_video"
        const val POSITION = "confirmed_seconds"
        const val REQUESTED = "video"
    }
}

private object Handoff {
    class Request(val id: String?, val seconds: Int) {
        val done = CompletableFuture<Boolean>()
    }
    val pending = AtomicReference<Request?>()
    fun send(context: Context, id: String?, seconds: Int): Boolean {
        require(id == null || VIDEO_ID.matches(id))
        val request = Request(id, seconds)
        if (!pending.compareAndSet(null, request)) return false
        return try {
            context.startActivity(Intent(context, LaunchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            request.done.get(6, TimeUnit.SECONDS)
        } catch (_: Exception) {
            false
        } finally {
            pending.compareAndSet(request, null)
        }
    }
}

class LaunchActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val request = Handoff.pending.get() ?: return finish()
        fun complete(launch: Boolean) {
            if (Handoff.pending.compareAndSet(request, null)) {
                val sent = launch && runCatching {
                    val target = if (request.id == null) packageManager.getLaunchIntentForPackage(PACKAGE)
                        else Intent(Intent.ACTION_VIEW, "https://www.youtube.com/watch?v=${request.id}&t=${maxOf(1, request.seconds)}s".toUri())
                            .setPackage(PACKAGE)
                    startActivity(requireNotNull(target))
                }.isSuccess
                request.done.complete(sent)
            }
            finish()
        }
        val lock = getSystemService(KeyguardManager::class.java)
        if (!lock.isKeyguardLocked) return complete(true)
        if (lock.isDeviceSecure) return complete(false)
        Handler(Looper.getMainLooper()).postDelayed({ complete(false) }, 4500)
        lock.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = complete(true)
            override fun onDismissCancelled() = complete(false)
            override fun onDismissError() = complete(false)
        })
    }
}
