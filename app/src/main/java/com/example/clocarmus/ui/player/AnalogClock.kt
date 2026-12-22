package com.example.clocarmus.ui.player

import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.clocarmus.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

@Composable
internal fun AnalogClock(style: AnalogClockStyle, grid: PlayerGrid, referencePreview: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now = produceState(
        initialValue = remember(referencePreview) {
            Calendar.getInstance(Locale.ENGLISH).apply {
                if (referencePreview) set(2026, Calendar.JANUARY, 30, 10, 30, 15)
            }
        },
        lifecycle, referencePreview
    ) {
        if (!referencePreview) {
            // The clock pane's outgoing crossfade has an inactive lifecycle too.
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    val time = Calendar.getInstance(Locale.ENGLISH)
                    value = time
                    delay(1000L - time.get(Calendar.MILLISECOND))
                }
            }
        }
    }
    val day by remember {
        derivedStateOf(structuralEqualityPolicy()) {
            val time = now.value
            ClockDay(time.get(Calendar.DAY_OF_WEEK), time.get(Calendar.DAY_OF_MONTH),
                time.get(Calendar.MONTH) + 1, time.get(Calendar.YEAR))
        }
    }
    val minuteOfDay by remember {
        derivedStateOf(structuralEqualityPolicy()) {
            now.value.get(Calendar.HOUR_OF_DAY) * 60 + now.value.get(Calendar.MINUTE)
        }
    }
    val dateLabel = remember(day) { String.format(Locale.ENGLISH, "%02d-%02d-%04d", day.day, day.month, day.year) }
    Box(grid.place(164f, 199f, 672f, 672f).semantics {
        val minutes = minuteOfDay
        val hour = minutes / 60
        contentDescription = String.format(Locale.ENGLISH, "%d:%02d %s",
            (hour + 11) % 12 + 1, minutes % 60, if (hour < 12) "AM" else "PM")
    }) {
        when (style) {
            AnalogClockStyle.CLASSIC -> ClassicClockFace(
                minuteOfDay = { minuteOfDay },
                second = { now.value.get(Calendar.SECOND) }
            )
            AnalogClockStyle.CLEAR_MINIMAL -> ClearMinimalClockFace(
                minuteOfDay = { minuteOfDay },
                second = { now.value.get(Calendar.SECOND) }
            )
            AnalogClockStyle.DETAILED -> DetailedClockFace(
                minuteOfDay = { minuteOfDay },
                second = { now.value.get(Calendar.SECOND) }
            )
        }
    }
    val labelSize = 74f * grid.scale
    PlayerLabel(clockWeekdays[day.weekday], grid.place(50f, 893f, 900f, 100f), labelSize)
    PlayerLabel(dateLabel, grid.place(50f, 998f, 900f, 100f), labelSize)
}

private data class ClockDay(val weekday: Int, val day: Int, val month: Int, val year: Int)
private val clockWeekdays = DateFormatSymbols(Locale.ENGLISH).weekdays

@Composable
private fun ClassicClockFace(minuteOfDay: () -> Int, second: () -> Int) {
    val tint = remember { ColorFilter.tint(Color.White) }
    Image(painterResource(R.drawable.analog_clock01_face), null, Modifier.fillMaxSize(), colorFilter = tint)
    // The source artwork starts at 12, 6 and just past 3. Offset each hand to read from 12.
    ClockHand(R.drawable.analog_clock01_second_hand, tint) { second() * 6f - 90.594175f }
    ClockHand(R.drawable.analog_clock01_hour_hand, tint) { minuteOfDay() % 720 * 0.5f }
    ClockHand(R.drawable.analog_clock01_minute_hand, tint) { minuteOfDay() % 60 * 6f - 180f }
}

// Center-dot coordinates normalized to the Clear minimal SVG viewport.
private val clearMinimalPivot = TransformOrigin(0.499518f, 0.499489f)

@Composable
internal fun ClearMinimalClockFace(minuteOfDay: () -> Int, second: () -> Int) {
    Image(painterResource(R.drawable.analog_clock_clear_face), null, Modifier.fillMaxSize())
    // The source hour hand points just left of 6, the minute hand toward 9,
    // and the red second hand toward 12.
    ClockHand(R.drawable.analog_clock_clear_hour_hand, pivot = clearMinimalPivot) {
        minuteOfDay() % 720 * 0.5f - 171.27f
    }
    ClockHand(R.drawable.analog_clock_clear_minute_hand, pivot = clearMinimalPivot) {
        minuteOfDay() % 60 * 6f + 90.06f
    }
    Image(painterResource(R.drawable.analog_clock_clear_center_dot), null, Modifier.fillMaxSize())
    ClockHand(R.drawable.analog_clock_clear_second_hand, pivot = clearMinimalPivot) { second() * 6f }
}

@Composable
internal fun DetailedClockFace(minuteOfDay: () -> Int, second: () -> Int) {
    val resources = LocalContext.current.resources
    val dial by produceState<ImageBitmap?>(null, resources) {
        value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeResource(resources, R.drawable.analog_clock_detailed_face)?.asImageBitmap()
        }
    }
    val dialImage = dial ?: return
    Image(dialImage, null, Modifier.fillMaxSize())
    // The center dot is at the viewport midpoint. The source hands point near 6, 9, and 12.
    ClockHand(R.drawable.analog_clock_detailed_hour_hand) { minuteOfDay() % 720 * 0.5f - 171.21f }
    ClockHand(R.drawable.analog_clock_detailed_minute_hand) { minuteOfDay() % 60 * 6f + 90.06f }
    Image(painterResource(R.drawable.analog_clock_detailed_center_dot), null, Modifier.fillMaxSize())
    ClockHand(R.drawable.analog_clock_detailed_second_hand) { second() * 6f }
}

@Composable
private fun ClockHand(
    @DrawableRes asset: Int,
    tint: ColorFilter? = null,
    pivot: TransformOrigin = TransformOrigin.Center,
    angle: () -> Float
) {
    Image(painterResource(asset), null, Modifier.fillMaxSize().graphicsLayer {
        transformOrigin = pivot
        rotationZ = angle()
    }, colorFilter = tint)
}
