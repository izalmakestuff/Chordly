package com.music.chordly.widget

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.music.chordly.playback.ACTION_TOGGLE_FAVORITE
import com.music.chordly.playback.ACTION_TOGGLE_SHUFFLE
import com.music.chordly.playback.PlaybackService
import com.music.chordly.playback.StableSessionPlayer
import com.music.chordly.R
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The widget's transport buttons.
 *
 * Playback is reached by **binding** the session, never by starting it. That is
 * the whole reason this is possible at all: `startService` and
 * `startForegroundService` are refused from the background on API 26+ and 31+,
 * and a tap on a home-screen widget is the background — but `bindService` is not
 * restricted, and a `MediaController` binds. Same handshake the app itself uses,
 * from [rememberMediaController][com.music.chordly.playback.rememberMediaController].
 *
 * Binding also creates [PlaybackService] when needed; its bounded persisted
 * queue is restored before the controller connects, so widget playback works
 * after process death without serializing the full live queue on progress ticks.
 */
class MediaWidgetActions : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action?.takeIf { it in ACTIONS } ?: return
        val app = context.applicationContext

        // The receiver and service share the main looper. Keep party, cast and
        // crossfade behavior by calling the active session wrapper, never raw ExoPlayer.
        val live = StableSessionPlayer.running?.current
        if (action in TRANSPORT && live != null && live.applicationLooper == Looper.myLooper() &&
            live.mediaItemCount > 0
        ) {
            live.transport(action)
            return
        }

        // Held open across the connect: a controller that arrives after the
        // broadcast has returned arrives in a process that may already be gone.
        val pending = goAsync()
        val handler = Handler(Looper.getMainLooper())
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()

        val done = AtomicBoolean(false)
        fun release() {
            if (!done.compareAndSet(false, true)) return
            MediaController.releaseFuture(future)
            runCatching { pending.finish() }
        }

        future.addListener(
            {
                runCatching { future.get() }.getOrNull()?.let { controller ->
                    runCatching { controller.execute(action) }
                }
                // Not released on the spot. The command has been sent, but the
                // service still has a stream to resolve before it goes foreground
                // and can hold itself up; dropping the last binding inside that
                // window is how a tap on play ends with a service that shut down
                // instead of one that started playing.
                handler.postDelayed(::release, SETTLE_MS)
            },
            ContextCompat.getMainExecutor(app),
        )
        // If the service never comes up, nothing above ever runs — and a
        // PendingResult that is never finished is a broadcast the system waits out
        // and then reports as not responding.
        handler.postDelayed(::release, GIVE_UP_MS)
    }

    private fun Player.transport(action: String) {
        // No live or restored queue means the buttons have nothing to control.
        if (mediaItemCount == 0) return
        when (action) {
            ACTION_PAUSE -> pause()
            ACTION_TOGGLE, ACTION_PLAY -> if (action == ACTION_TOGGLE && playWhenReady && playbackState != Player.STATE_ENDED) {
                pause()
            } else {
                // Sitting at the end of the queue, play() alone would set
                // playWhenReady on a player with nowhere left to go.
                if (playbackState == Player.STATE_ENDED) seekTo(0L)
                prepareIfIdle()
                play()
            }
            // Skipping does not start anything that wasn't already started —
            // skipping while paused leaves you paused, here as everywhere else.
            // The prepare is so the new track actually loads, and so the session
            // reports it and the widget follows.
            ACTION_NEXT -> {
                seekToNextMediaItem()
                prepareIfIdle()
            }
            ACTION_PREVIOUS -> {
                seekToPreviousMediaItem()
                prepareIfIdle()
            }
        }
    }

    private fun MediaController.execute(action: String) {
        if (action in TRANSPORT) return transport(action)
        if (mediaItemCount == 0) return
        when (action) {
            // The same session commands the notification's Favorite and Shuffle
            // send, so the service does the work — optimistic like with a
            // YouTube write behind it, shuffle as one queue transaction — and
            // republishes the widget state when it has.
            ACTION_LIKE -> sendCustomCommand(
                SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY),
                Bundle.EMPTY,
            )
            ACTION_SHUFFLE -> sendCustomCommand(
                SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY),
                Bundle.EMPTY,
            )
        }
    }

    /** An idle player ignores transport commands until it is prepared. */
    private fun Player.prepareIfIdle() {
        if (playbackState == Player.STATE_IDLE) prepare()
    }

    companion object {

        const val ACTION_PLAY = "com.music.chordly.widget.PLAY"
        const val ACTION_PAUSE = "com.music.chordly.widget.PAUSE"

        internal fun transportIcon(playing: Boolean) = if (playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play

        internal fun transportAction(playing: Boolean) = if (playing) ACTION_PAUSE else ACTION_PLAY

        const val ACTION_TOGGLE = "com.music.chordly.widget.TOGGLE"
        const val ACTION_NEXT = "com.music.chordly.widget.NEXT"
        const val ACTION_PREVIOUS = "com.music.chordly.widget.PREVIOUS"
        const val ACTION_LIKE = "com.music.chordly.widget.LIKE"
        const val ACTION_SHUFFLE = "com.music.chordly.widget.SHUFFLE"

        fun pendingIntent(context: Context, action: String): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                // Distinct per action, so the buttons cannot collapse into
                // one PendingIntent — extras are ignored when they are compared,
                // and only the request code and the action tell them apart.
                REQUEST_BASE + ACTIONS.indexOf(action),
                Intent(context, MediaWidgetActions::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        private val TRANSPORT = setOf(ACTION_TOGGLE, ACTION_PLAY, ACTION_PAUSE, ACTION_NEXT, ACTION_PREVIOUS)
        private val ACTIONS =
            listOf(ACTION_TOGGLE, ACTION_NEXT, ACTION_PREVIOUS, ACTION_LIKE, ACTION_SHUFFLE, ACTION_PLAY, ACTION_PAUSE)

        private const val REQUEST_BASE = 100

        /** How long the binding is kept after the command, so the service can settle. */
        private const val SETTLE_MS = 2_000L

        /** Backstop for a session that never connects. Inside the broadcast window. */
        private const val GIVE_UP_MS = 7_000L
    }
}
