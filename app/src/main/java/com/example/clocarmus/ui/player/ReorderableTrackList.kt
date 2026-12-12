package com.example.clocarmus.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R
import kotlinx.coroutines.flow.first

internal val LocalReorderFrameObserver = compositionLocalOf<(() -> Unit)?> { null }

/** Each threshold is the original midpoint of the row being displaced. */
internal fun reorderTarget(from: Int, centerDelta: Float, pitch: Int, lastIndex: Int): Int =
    (from + (centerDelta / pitch).toInt()).coerceIn(0, lastIndex)

private class TrackDrag(val ids: List<String>, val from: Int, val grabOffset: Float, finger: Float) {
    val id = ids[from]
    var fingerY by mutableFloatStateOf(finger)
    var target by mutableIntStateOf(from)
    var settling by mutableStateOf(false)
}

/**
 * Keep the gesture and lifted row outside the lazy items so either can outlive the source slot.
 * Stable item keys let the neighbors animate into their next slots.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun <T> ReorderableTrackList(
    modifier: Modifier,
    grid: PlayerGrid,
    rows: List<T>,
    ids: List<String>,
    scroll: LazyListState,
    enabled: Boolean,
    trailingGap: Boolean,
    onMove: (List<String>, String, Int) -> Unit,
    inactivity: BrowsingReturnInactivity? = null,
    scrollbar: @Composable (List<T>, Boolean) -> Unit,
    rowContent: @Composable (T, lifted: Boolean, interactive: Boolean, moveBy: (Int) -> Boolean) -> Unit
) {
    val height = (126f * grid.scale).dp
    val gap = (14f * grid.scale).dp
    val density = LocalDensity.current
    val rowPx = with(density) { height.roundToPx() }
    val pitch = rowPx + with(density) { gap.roundToPx() }
    val shape = RoundedCornerShape((36f * grid.scale).dp)
    val shadow = with(density) { (12f * grid.scale).dp.toPx() }
    val latestIds by rememberUpdatedState(ids)
    val latestMove by rememberUpdatedState(onMove)
    val onAutoScrollFrameRequest = LocalReorderFrameObserver.current
    var drag by remember(scroll, rowPx, pitch) { mutableStateOf<TrackDrag?>(null) }
    val active = drag?.takeIf { enabled && (it.settling || it.ids == ids) }
    val preview = active?.takeIf { !it.settling }
    val shown = if (preview == null) rows else movedRowPreview(rows, preview.from, preview.target)
    val shownIds = if (preview == null) ids else movedRowPreview(ids, preview.from, preview.target)
    val settle = active?.takeIf { it.settling }
    val progress = remember(settle) { Animatable(0f) }

    fun scrollPixels() = scroll.firstVisibleItemIndex.toLong() * pitch + scroll.firstVisibleItemScrollOffset
    // Prevent the first visible key from pulling the viewport along when it changes slots.
    fun keepViewport() {
        scroll.requestScrollToItem(scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset)
    }
    fun updateTarget(gesture: TrackDrag) {
        val delta = scrollPixels() - gesture.from.toLong() * pitch + gesture.fingerY - gesture.grabOffset
        val target = reorderTarget(gesture.from, delta, pitch, gesture.ids.lastIndex)
        if (target != gesture.target) {
            keepViewport()
            gesture.target = target
        }
    }

    LaunchedEffect(enabled, ids) {
        if (!enabled || drag?.let { !it.settling && it.ids != ids } == true) drag = null
    }
    if (inactivity != null) {
        DisposableEffect(inactivity) { onDispose { inactivity.setScrolling(false) } }
        LaunchedEffect(active != null, scroll.isScrollInProgress) {
            inactivity.setScrolling(active != null || scroll.isScrollInProgress)
        }
    }
    LaunchedEffect(settle) {
        if (settle != null) {
            progress.animateTo(1f, tween(180))
            if (drag === settle) drag = null
        }
    }
    LaunchedEffect(preview) {
        if (preview == null) return@LaunchedEffect
        scroll.stopScroll()
        val edge = pitch * 0.75f
        fun isDragging() = drag === preview && !preview.settling && preview.ids == latestIds
        fun edgeSpeed(): Float {
            val finger = preview.fingerY
            val bottom = scroll.layoutInfo.viewportEndOffset
            return when {
                finger < edge -> if (scroll.canScrollBackward) -((edge - finger) / edge).coerceIn(0f, 1f) else 0f
                finger > bottom - edge -> if (scroll.canScrollForward) ((finger - (bottom - edge)) / edge).coerceIn(0f, 1f) else 0f
                else -> 0f
            }
        }
        var previousFrame: Long? = null
        while (isDragging()) {
            if (edgeSpeed() == 0f) {
                previousFrame = null
                snapshotFlow { !isDragging() || edgeSpeed() != 0f }.first { it }
                continue
            }
            onAutoScrollFrameRequest?.invoke()
            val frame = withFrameNanos { it }
            if (!isDragging()) break
            val speed = edgeSpeed()
            val previous = previousFrame
            previousFrame = frame.takeIf { speed != 0f }
            if (previous == null || speed == 0f) continue
            val elapsedSeconds = ((frame - previous) / 1_000_000_000f).coerceAtMost(0.05f)
            if (scroll.scrollBy(speed * pitch * 9f * elapsedSeconds) != 0f) {
                updateTarget(preview)
            }
        }
    }

    Box(modifier.clipToBounds()) {
        LazyColumn(Modifier.fillMaxSize(), state = scroll, userScrollEnabled = enabled && active == null) {
            items(shown.size, key = { shownIds[it] }) { index ->
                val id = shownIds[index]
                Column(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                    if (id == active?.id) Spacer(Modifier.height(height))
                    else rowContent(shown[index], false, enabled && active == null) { step ->
                        val target = index + step
                        val canMove = enabled && drag == null && latestIds == ids && target in ids.indices
                        if (canMove) {
                            keepViewport()
                            latestMove(ids, id, target)
                        }
                        canMove
                    }
                    if (trailingGap || index != shown.lastIndex) Spacer(Modifier.height(gap))
                }
            }
        }
        val liftedIndex = if (preview != null) preview.from else settle?.let { ids.indexOf(it.id) } ?: -1
        if (active != null && liftedIndex in rows.indices) {
            Box(Modifier.fillMaxWidth().height(height).graphicsLayer {
                val start = active.fingerY - active.grabOffset
                val end = liftedIndex.toLong() * pitch - scrollPixels()
                translationY = if (settle == null) start else start + (end - start) * progress.value
                this.shape = shape
                shadowElevation = shadow * (1f - progress.value)
            }) {
                rowContent(rows[liftedIndex], true, false) { false }
            }
        }
        // The stationary handle strip continues to receive events when the grabbed slot scrolls away.
        if (enabled) Box(Modifier.offset(x = (16f * grid.scale).dp)
            .width((96f * grid.scale).dp).fillMaxHeight().pointerInput(scroll, rowPx, pitch) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (drag != null) return@awaitEachGesture
                    val item = scroll.layoutInfo.visibleItemsInfo.firstOrNull {
                        down.position.y >= it.offset && down.position.y < it.offset + rowPx
                    } ?: return@awaitEachGesture
                    val original = latestIds
                    if (original.getOrNull(item.index) != item.key) return@awaitEachGesture
                    val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        ?: return@awaitEachGesture
                    if (original != latestIds || start.id != down.id) return@awaitEachGesture

                    val gesture = TrackDrag(original, item.index, down.position.y - item.offset, start.position.y)
                    drag = gesture
                    updateTarget(gesture)
                    try {
                        val released = verticalDrag(start.id) { change ->
                            if (change.id == down.id && drag === gesture && original == latestIds) {
                                gesture.fingerY = change.position.y
                                updateTarget(gesture)
                            }
                            change.consume()
                        }
                        if (drag === gesture && original == latestIds) {
                            val up = currentEvent.changes.firstOrNull { it.id == down.id && !it.pressed }
                            val target = if (released && up != null) {
                                gesture.fingerY = up.position.y
                                updateTarget(gesture)
                                gesture.target
                            } else gesture.from
                            if (target != gesture.target) keepViewport()
                            gesture.settling = true
                            if (target != gesture.from) latestMove(original, gesture.id, target)
                        }
                    } finally {
                        if (drag === gesture && !gesture.settling) drag = null
                    }
                }
            })
    }
    scrollbar(shown, active == null)
}

@Composable
internal fun BoxScope.TrackReorderHandle(
    grid: PlayerGrid, title: String, color: Color, interactive: Boolean, moveBy: (Int) -> Boolean
) {
    val actions = if (interactive) Modifier.semantics {
        contentDescription = "Reorder $title"
        customActions = listOf(
            CustomAccessibilityAction("Move up") { moveBy(-1) },
            CustomAccessibilityAction("Move down") { moveBy(1) }
        )
    } else Modifier
    Image(painterResource(R.drawable.queue_handle), null,
        Modifier.align(Alignment.CenterStart).padding(start = (52f * grid.scale).dp)
            .size((26f * grid.scale).dp, (48f * grid.scale).dp).then(actions),
        colorFilter = ColorFilter.tint(color))
}
