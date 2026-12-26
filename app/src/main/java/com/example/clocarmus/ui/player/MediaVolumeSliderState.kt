package com.example.clocarmus.ui.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun rememberMediaVolumeSlider(referencePreview: Boolean): MediaVolumeSliderState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val volume = remember(context) {
        val audio = context.getSystemService(AudioManager::class.java)
        object : MediaStreamVolume {
            override fun maximum() = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            override fun level() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            override fun isMuted() = audio.isStreamMute(AudioManager.STREAM_MUSIC)
            override fun setLevel(level: Int) = audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
        }
    }
    val slider = remember(volume, scope, referencePreview) {
        MediaVolumeSliderState(volume, scope, referencePreview)
    }

    if (referencePreview) return slider
    LifecycleStartEffect(context, slider) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // Android can announce the same adjustment for several aliased streams.
                val stream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", AudioManager.STREAM_MUSIC)
                if (stream == AudioManager.STREAM_MUSIC) slider.requestSync()
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION").apply {
            addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
            addAction("android.media.STREAM_DEVICES_CHANGED_ACTION")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        var registered = true
        slider.sync(animateChange = false)
        onStopOrDispose {
            // Lifecycle 2.8.3 can call cleanup on both stop and subsequent disposal.
            if (registered) {
                registered = false
                context.unregisterReceiver(receiver)
                slider.stop()
            }
        }
    }
    return slider
}

internal interface MediaStreamVolume {
    fun maximum(): Int
    fun level(): Int
    fun isMuted(): Boolean
    fun setLevel(level: Int)
}

internal class MediaVolumeSliderState(
    private val volume: MediaStreamVolume,
    private val scope: CoroutineScope,
    referencePreview: Boolean
) {
    private val maxLevel = volume.maximum().coerceAtLeast(1)
    private var lastLevel: Int? = null
    private var animation: Job? = null
    private var pendingSync: Job? = null
    var value by mutableFloatStateOf(if (referencePreview) .62f else 0f)
        private set
    var isMuted by mutableStateOf(false)
        private set

    fun requestSync() {
        if (pendingSync?.isActive == true) return
        pendingSync = scope.launch {
            withFrameNanos { }
            sync()
        }
    }

    fun sync(animateChange: Boolean = true) {
        val level = volume.level()
        isMuted = level == 0 || volume.isMuted()
        applyLevel(level, animateChange)
    }

    private fun applyLevel(level: Int, animateChange: Boolean) {
        if (animateChange && level == lastLevel) return
        lastLevel = level
        cancelAnimation()
        val target = level.toFloat() / maxLevel
        if (!animateChange) {
            value = target
            return
        }
        animation = scope.launch {
            animate(value, target, animationSpec = tween(durationMillis = 160)) { frame, _ ->
                value = frame
            }
        }
    }

    fun setFromSlider(fraction: Float) {
        val level = (fraction * maxLevel).toInt()
        if (level == lastLevel) {
            cancelAnimation()
            value = level.toFloat() / maxLevel
            return
        }
        volume.setLevel(level)
        // Use the applied level immediately, including any platform volume limit.
        // Reconcile explicit mute with the coalesced broadcast refresh.
        val applied = volume.level()
        isMuted = applied == 0
        applyLevel(applied, animateChange = false)
        requestSync()
    }

    fun stop() {
        pendingSync?.cancel()
        pendingSync = null
        cancelAnimation()
    }

    private fun cancelAnimation() {
        animation?.cancel()
        animation = null
    }
}
