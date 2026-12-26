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
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    val slider = remember(audio, scope, referencePreview) {
        MediaVolumeSliderState(audio, scope, referencePreview)
    }

    if (referencePreview) return slider
    LifecycleStartEffect(context, slider) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // Android can announce the same adjustment for several aliased streams.
                val stream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", AudioManager.STREAM_MUSIC)
                if (stream == AudioManager.STREAM_MUSIC) slider.sync()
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
                slider.cancelAnimation()
            }
        }
    }
    return slider
}

internal class MediaVolumeSliderState(
    private val audio: AudioManager,
    private val scope: CoroutineScope,
    referencePreview: Boolean
) {
    private val stream = AudioManager.STREAM_MUSIC
    private val maxLevel = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
    private var lastLevel: Int? = null
    private var animation: Job? = null
    var value by mutableFloatStateOf(if (referencePreview) .62f else 0f)
        private set
    var isMuted by mutableStateOf(false)
        private set

    fun sync(animateChange: Boolean = true) {
        val level = audio.getStreamVolume(stream)
        isMuted = level == 0 || audio.isStreamMute(stream)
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
        audio.setStreamVolume(stream, level, 0)
        sync(animateChange = false)
    }

    fun cancelAnimation() {
        animation?.cancel()
        animation = null
    }
}
