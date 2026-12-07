package com.example.clocarmus.ui.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun rememberMediaVolumeSlider(referencePreview: Boolean): MediaVolumeSliderState {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    val slider = remember(audio, scope, referencePreview) {
        MediaVolumeSliderState(audio, scope, referencePreview)
    }

    DisposableEffect(context, lifecycle, slider) {
        if (referencePreview) return@DisposableEffect onDispose {}
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = slider.sync()
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = slider.sync()
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) slider.sync()
        }
        // AudioService sends these before the persisted volume setting changes.
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION").apply {
            addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        lifecycle.addObserver(lifecycleObserver)
        slider.sync()
        onDispose {
            lifecycle.removeObserver(lifecycleObserver)
            context.contentResolver.unregisterContentObserver(observer)
            context.unregisterReceiver(receiver)
            slider.cancelAnimation()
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
    private var lastLevel = audio.getStreamVolume(stream)
    private var animation: Job? = null
    var value by mutableFloatStateOf(if (referencePreview) .62f else lastLevel.toFloat() / maxLevel)
        private set

    fun sync() {
        val level = audio.getStreamVolume(stream)
        if (level == lastLevel) return
        lastLevel = level
        cancelAnimation()
        animation = scope.launch {
            animate(value, level.toFloat() / maxLevel, animationSpec = tween(durationMillis = 160)) { frame, _ ->
                value = frame
            }
        }
    }

    fun setFromSlider(fraction: Float) {
        cancelAnimation()
        val level = (fraction * maxLevel).toInt()
        if (level != lastLevel) {
            audio.setStreamVolume(stream, level, 0)
            lastLevel = audio.getStreamVolume(stream)
        }
        value = lastLevel.toFloat() / maxLevel
    }

    fun cancelAnimation() {
        animation?.cancel()
        animation = null
    }
}
