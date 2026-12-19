package com.example.clocarmus.ui.player

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.test.InstrumentationTestCase
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.example.clocarmus.MainActivity
import kotlin.math.roundToInt

@Suppress("DEPRECATION")
class PlayerSliderRenderingTest : InstrumentationTestCase() {
    fun testFillStaysInsideTheRoundedTrackAtLowValues() {
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("reference_preview", true)
        )
        val density = activity.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).roundToInt()
        val sliderWidth = px(200)
        val rowHeight = px(64)
        val bitmap = Bitmap.createBitmap(sliderWidth * 2, rowHeight * 4, Bitmap.Config.ARGB_8888)
        try {
            lateinit var view: ComposeView
            instrumentation.runOnMainSync {
                view = ComposeView(activity).apply {
                    setContent {
                        Row(Modifier.background(androidx.compose.ui.graphics.Color.Black)) {
                            for (volume in listOf(true, false)) {
                                Column {
                                    for (value in listOf(0f, 0.06f, 0.5f, 1f)) {
                                        PlayerSlider(
                                            value, {}, Modifier.size(200.dp, 64.dp),
                                            label = "Slider", scale = 1f, volume = volume,
                                            pointers = SliderPointers()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                activity.setContentView(view)
            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync { view.draw(Canvas(bitmap)) }
            for (column in 0..1) {
                val left = sliderWidth * column
                fun pixel(row: Int, x: Int, y: Int) = bitmap.getPixel(left + px(x), row * rowHeight + px(y))
                val track = pixel(0, 6, 32)
                assertEquals(Color.rgb(0x33, 0x33, 0x4d), track)
                assertEquals(Color.WHITE, pixel(1, 6, 32))
                assertEquals(track, pixel(1, 13, 32))
                val nearTop = if (column == 0) 4 else 10
                assertFalse(pixel(0, 6, nearTop) == Color.WHITE)
                assertEquals(pixel(0, 6, nearTop), pixel(1, 6, nearTop))
                assertEquals(Color.WHITE, pixel(2, 75, 32))
                assertEquals(track, pixel(2, 125, 32))
                assertEquals(Color.WHITE, pixel(3, 194, 32))
            }
        } finally {
            bitmap.recycle()
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
