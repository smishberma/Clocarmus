package com.example.clocarmus.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R
import kotlin.math.acos

internal const val VOLUME_TRACK_HEIGHT = 61f

@Composable
internal fun MediaVolumeSlider(
    state: MediaVolumeSliderState,
    modifier: Modifier,
    scale: Float,
    pointers: SliderPointers,
    onInteraction: () -> Unit
) {
    // Read animation frames here so they only recompose the volume control.
    PlayerSlider(
        value = state.value,
        onValueChange = {
            onInteraction()
            state.setFromSlider(it)
        },
        modifier = modifier, label = "Media volume", scale = scale, volume = true,
        pointers = pointers, muted = state.isMuted
    )
}

@Composable
internal fun PlayerSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier,
                         label: String, scale: Float, volume: Boolean = false,
                         enabled: Boolean = true, gestureKey: Any? = Unit, pointers: SliderPointers,
                         muted: Boolean = false, onPreview: (Float?) -> Unit = {}) {
    val update by rememberUpdatedState(onValueChange)
    val previewUpdate by rememberUpdatedState(onPreview)
    val currentValue by rememberUpdatedState(value.coerceIn(0f, 1f))
    val currentGestureKey by rememberUpdatedState(gestureKey)
    var dragValue by remember(gestureKey, enabled) { mutableStateOf<Float?>(null) }
    val displayedValue = dragValue ?: currentValue
    val trackHeight = (if (volume) VOLUME_TRACK_HEIGHT else 49f) * scale
    val density = LocalDensity.current
    val trackPx = with(density) { trackHeight.dp.toPx() }
    // Preserve the seek grab area established by the former 66-pixel thumb.
    val targetPx = with(density) { maxOf(48f, if (volume) 0f else 66f * scale).dp.toPx() }
    Box(modifier.defaultMinSize(minHeight = 48.dp).semantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo(displayedValue, 0f..1f)
        if (!enabled) disabled()
        setProgress {
            if (enabled) update(it.coerceIn(0f, 1f))
            enabled
        }
    }.pointerInput(gestureKey, enabled, targetPx, pointers) {
        try {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (!enabled) return@awaitEachGesture
                val keyAtStart = currentGestureKey
                val drag = SliderDrag(currentValue, down.position.x, down.position.y,
                    size.width.toFloat(), size.height.toFloat(), targetPx, viewConfiguration.touchSlop)
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || change.isConsumed || currentGestureKey != keyAtStart) break
                        if (!change.pressed) {
                            // A second finger still held means the initiating pointer was lost.
                            if (pointers.pressedCount == 0) {
                                drag.finish()?.let { if (!volume) update(it) }
                            }
                            break
                        }
                        drag.move(change.position.x, change.position.y)?.let {
                            change.consume()
                            dragValue = it
                            if (volume) update(it) else previewUpdate(it)
                        }
                    }
                } finally {
                    drag.cancel()
                    dragValue = null
                    previewUpdate(null)
                }
            }
        } finally {
            dragValue = null
            previewUpdate(null)
        }
    }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val origin = Offset(0f, (size.height - trackPx) / 2)
            val radius = trackPx / 2
            val corners = CornerRadius(radius)
            val trackSize = Size(size.width, trackPx)
            drawRoundRect(Color.White.copy(alpha = 0.3f), origin, trackSize, corners)
            val fillWidth = size.width * displayedValue
            if (fillWidth >= trackPx) {
                drawRoundRect(Color.White, origin, Size(fillWidth, trackPx), corners)
            } else if (fillWidth > 0f) {
                val leftCap = Rect(origin, Size(trackPx, trackPx))
                val fillCap = leftCap.translate(fillWidth - trackPx, 0f)
                // The caps meet halfway across the fill. Build their two visible arcs directly
                // because Android 6 can crash when intersecting these paths with Path.op.
                val angle = Math.toDegrees(acos(1.0 - fillWidth / trackPx)).toFloat()
                val sliver = Path().apply {
                    arcTo(fillCap, -angle, 2 * angle, forceMoveTo = true)
                    arcTo(leftCap, 180f - angle, 2 * angle, forceMoveTo = false)
                    close()
                }
                drawPath(sliver, Color.White)
            }
        }
        if (volume) {
            val icon = if (muted) R.drawable.player_audio_mute else R.drawable.player_volume_slider_icon
            Image(
                painterResource(icon), null,
                Modifier.align(Alignment.CenterStart).padding(start = (15f * scale).dp).size(trackHeight.dp),
                contentScale = ContentScale.Fit
            )
        }
    }
}

