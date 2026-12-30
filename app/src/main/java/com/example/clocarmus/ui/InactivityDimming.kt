package com.example.clocarmus.ui

import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import android.view.animation.LinearInterpolator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color

private const val IDLE_MILLIS = 120_000L
private const val FADE_MILLIS = 1_000L
private const val DIM_OPACITY = 0.7f

/** One main-thread timer and gesture guard for the activity and its dialog windows. */
internal class InactivityDimming(private val idleMillis: Long = IDLE_MILLIS) {
    var opacity by mutableFloatStateOf(0f)
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var enabled = false
    private var resumed = false
    private var dimming = false
    private var touchWindow: Window? = null
    private var consumeTouch = false
    // Consumed wake gestures bypass the player's Compose touch observer.
    var onWakeTouch: ((held: Boolean) -> Unit)? = null
    private val fade = ValueAnimator.ofFloat(0f, DIM_OPACITY).apply {
        duration = FADE_MILLIS
        interpolator = LinearInterpolator()
        addUpdateListener { opacity = it.animatedValue as Float }
    }
    private val startDimming = Runnable {
        dimming = true
        fade.start()
    }

    fun setEnabled(value: Boolean) {
        if (enabled == value) return
        enabled = value
        reset()
    }

    fun setResumed(value: Boolean) {
        resumed = value
        if (!value) touchWindow?.let(::endTouch)
        reset()
    }

    fun reset() {
        handler.removeCallbacks(startDimming)
        if (dimming) {
            fade.cancel()
            dimming = false
            opacity = 0f
        }
        if (enabled && resumed && touchWindow == null) handler.postDelayed(startDimming, idleMillis)
    }

    fun attach(window: Window): () -> Unit {
        val original = window.callback
        val callback = object : Window.Callback by original {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean =
                handleTouch(window, event.actionMasked) || original.dispatchTouchEvent(event)

            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN && event.keyCode in mediaKeys) reset()
                return original.dispatchKeyEvent(event)
            }
        }
        window.callback = callback
        return {
            if (window.callback === callback) window.callback = original
            endTouch(window)
        }
    }

    private fun handleTouch(window: Window, action: Int): Boolean {
        if (action == MotionEvent.ACTION_DOWN) {
            touchWindow = window
            consumeTouch = dimming
            reset()
            if (consumeTouch) onWakeTouch?.invoke(true)
        } else if (action == MotionEvent.ACTION_OUTSIDE) {
            val consume = dimming || (touchWindow === window && consumeTouch)
            reset()
            return consume
        }
        val consume = touchWindow === window && consumeTouch
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) endTouch(window)
        return consume
    }

    private fun endTouch(window: Window) {
        if (touchWindow !== window) return
        touchWindow = null
        if (consumeTouch) onWakeTouch?.invoke(false)
        consumeTouch = false
        reset()
    }
}

private val mediaKeys = setOf(
    KeyEvent.KEYCODE_HEADSETHOOK,
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
    KeyEvent.KEYCODE_MEDIA_PLAY,
    KeyEvent.KEYCODE_MEDIA_PAUSE,
    KeyEvent.KEYCODE_MEDIA_STOP,
    KeyEvent.KEYCODE_MEDIA_NEXT,
    KeyEvent.KEYCODE_MEDIA_PREVIOUS,
    KeyEvent.KEYCODE_MEDIA_REWIND,
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
    KeyEvent.KEYCODE_VOLUME_UP,
    KeyEvent.KEYCODE_VOLUME_DOWN,
    KeyEvent.KEYCODE_VOLUME_MUTE,
)

internal val LocalInactivityDimming = staticCompositionLocalOf<InactivityDimming?> { null }

internal fun Modifier.inactivityOverlay(dimming: InactivityDimming): Modifier = drawWithContent {
    drawContent()
    val opacity = dimming.opacity
    if (opacity > 0f) drawRect(Color.Black, alpha = opacity)
}
