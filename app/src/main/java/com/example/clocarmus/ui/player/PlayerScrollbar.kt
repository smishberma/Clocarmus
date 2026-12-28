package com.example.clocarmus.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val PILL_WIDTH = 15f
private const val MIN_PILL_LENGTH = 88f
private const val SCROLL_TOUCH_WIDTH = 48f

// Both gestures and accessibility use the same clamped mapping, including both endpoints.
internal fun fastScrollFraction(pillTop: Float, travel: Float): Float =
    if (travel > 0f) (pillTop / travel).coerceIn(0f, 1f) else 0f

internal fun fastScrollLetter(titles: List<String>, fraction: Float): String =
    titles.getOrNull(((titles.size - 1).coerceAtLeast(0) * fraction.coerceIn(0f, 1f)).roundToInt())
        ?.firstOrNull()?.uppercaseChar()?.toString().orEmpty()

// Reserve a pixel of travel for content that overflows by only a few pixels.
internal fun scrollbarPillLength(track: Float, viewport: Int, maximum: Int, minimum: Float): Float {
    if (viewport <= 0 || maximum <= 0) return 0f
    val longest = (track - 1f).coerceAtLeast(0f)
    val proportional = track * (viewport / (viewport.toDouble() + maximum)).toFloat()
    return proportional.coerceIn(minimum.coerceAtMost(longest), longest)
}

@Composable
internal fun BrowserScrollbar(
    grid: PlayerGrid, scroll: LazyListState, geometry: BrowserListGeometry,
    viewport: Int, titles: List<String>, searchName: String, top: Float,
    showAlphabetIndicator: Boolean, enabled: Boolean = true, height: Float = 708f, centerX: Float = 932f
) {
    val maximum = geometry.maximum(viewport)
    val pixels = { geometry.pixels(scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset) }
    PlayerScrollbar(grid, pixels, maximum, viewport, top, height, centerX,
        label = searchName, titles = titles, showAlphabetIndicator = showAlphabetIndicator,
        scrolling = scroll.isScrollInProgress, enabled = enabled) { value ->
        val target = geometry.position(value)
        scroll.scrollToItem(target.index, target.offset)
    }
}

@Composable
internal fun TrackScrollbar(
    grid: PlayerGrid, scroll: ScrollState, titles: List<String> = emptyList(), searchName: String? = null,
    top: Float = 312f, showAlphabetIndicator: Boolean = true, height: Float = 708f, centerX: Float = 932f
) {
    PlayerScrollbar(grid, { scroll.value }, scroll.maxValue, scroll.viewportSize, top, height, centerX,
        label = searchName, titles = titles, showAlphabetIndicator = searchName != null && showAlphabetIndicator,
        scrolling = scroll.isScrollInProgress,
        scrollTo = if (searchName == null) null else { value -> scroll.scrollTo(value) })
}

@Composable
internal fun QueueScrollbar(
    grid: PlayerGrid, scroll: LazyListState, rowPx: Float, viewportPx: Float,
    titles: List<String>, showAlphabetIndicator: Boolean = true, label: String = "queue",
    top: Float = 294f, enabled: Boolean = true
) {
    val maximum = (titles.size * rowPx - viewportPx).roundToInt().coerceAtLeast(0)
    val pixels = { (scroll.firstVisibleItemIndex * rowPx + scroll.firstVisibleItemScrollOffset).roundToInt() }
    PlayerScrollbar(grid, pixels, maximum, viewportPx.roundToInt(), top,
        label = label, titles = titles, showAlphabetIndicator = showAlphabetIndicator,
        scrolling = scroll.isScrollInProgress, enabled = enabled) { value ->
        scroll.scrollToItem((value / rowPx).toInt(), (value % rowPx).roundToInt())
    }
}

@Composable
private fun PlayerScrollbar(
    grid: PlayerGrid, pixels: () -> Int, maximum: Int, viewport: Int, top: Float,
    height: Float = 708f, centerX: Float = 932f, label: String? = null, titles: List<String> = emptyList(),
    showAlphabetIndicator: Boolean = false, scrolling: Boolean = false, enabled: Boolean = true,
    scrollTo: (suspend (Int) -> Unit)? = null
) {
    if (maximum <= 0 || viewport <= 0) return
    // Read the live scroll position in the layer, semantics and gesture callbacks.
    // Moving the pill should not recompose the rail or redraw its vector end caps.
    val fraction = { pixels().coerceIn(0, maximum).toFloat() / maximum }
    val pill = painterResource(R.drawable.track_scroll_pill_new)
    val density = LocalDensity.current
    val minLength = with(density) { (MIN_PILL_LENGTH * grid.scale).dp.toPx() }
    val pillWidth = with(density) { (PILL_WIDTH * grid.scale).dp.toPx() }
    val position = grid.place(centerX - SCROLL_TOUCH_WIDTH / 2f, top, SCROLL_TOUCH_WIDTH, height)
    var dragging by remember { mutableStateOf(false) }
    val interaction = if (label == null || scrollTo == null) Modifier else {
        val scope = rememberCoroutineScope()
        val currentFraction by rememberUpdatedState(fraction)
        val latestScrollTo by rememberUpdatedState(scrollTo)
        fun jump(offset: Int) {
            scope.launch { latestScrollTo(offset) }
        }
        fun offsetFor(target: Float) = (target.coerceIn(0f, 1f).toDouble() * maximum).roundToInt()

        Modifier.semantics {
            contentDescription = "$label scrollbar"
            val progress = fraction()
            if (showAlphabetIndicator) stateDescription = fastScrollLetter(titles, progress)
            progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
            setProgress { if (enabled) { jump(offsetFor(it)); true } else false }
        }.pointerInput(viewport, maximum, minLength, enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val track = size.height.toFloat()
                val length = scrollbarPillLength(track, viewport, maximum, minLength)
                val travel = track - length
                val pillTop = currentFraction() * travel
                // Grabbing the pill preserves the finger's offset; tapping the track centers it.
                val grabOffset = if (down.position.y in pillTop..(pillTop + length))
                    down.position.y - pillTop else length / 2f
                dragging = true
                down.consume()
                var lastOffset = offsetFor(fastScrollFraction(down.position.y - grabOffset, travel))
                jump(lastOffset)
                try {
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        val offset = offsetFor(fastScrollFraction(change.position.y - grabOffset, travel))
                        if (offset != lastOffset) {
                            lastOffset = offset
                            jump(offset)
                        }
                    } while (true)
                } finally {
                    dragging = false
                }
            }
        }
    }

    Canvas(position.then(interaction).graphicsLayer {
        val length = scrollbarPillLength(size.height, viewport, maximum, minLength)
        translationY = (size.height - length) * fraction()
    }) {
        val length = scrollbarPillLength(size.height, viewport, maximum, minLength)
        val left = (size.width - pillWidth) / 2f
        val radius = pillWidth / 2f
        val artwork = Size(pillWidth, pillWidth * pill.intrinsicSize.height / pill.intrinsicSize.width)
        // Scale the artwork uniformly at either end and change only the length of the white center.
        translate(left, 0f) {
            clipRect(left = 0f, top = 0f, right = pillWidth, bottom = radius) {
                with(pill) { draw(artwork) }
            }
            drawRect(Color.White, Offset(0f, radius), Size(pillWidth, (length - pillWidth).coerceAtLeast(0f)))
            clipRect(left = 0f, top = length - radius, right = pillWidth, bottom = length) {
                translate(top = length - artwork.height) {
                    with(pill) { draw(artwork) }
                }
            }
        }
    }
    if (showAlphabetIndicator && (dragging || scrolling)) {
        val letter by remember(titles, fraction) {
            derivedStateOf { fastScrollLetter(titles, fraction()) }
        }
        PlayerLabel(letter,
            grid.place(806f, top, 88f, 88f)
                .offset { IntOffset(0, ((height - 88f) * grid.scale * fraction()).dp.roundToPx()) }
                .clip(RoundedCornerShape(percent = 50)).background(Color(0xff494949)),
            54f * grid.scale, bold = true)
    }
}
