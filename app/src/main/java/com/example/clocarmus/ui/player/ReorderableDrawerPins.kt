package com.example.clocarmus.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val DRAWER_DOCK_START = 12f
internal const val DRAWER_DOCK_WIDTH = 880f
private const val PIN_CENTER_X = DRAWER_DOCK_START + DRAWER_COLUMN_WIDTH / 2
private const val PIN_CENTER_Y = 119f
private const val EDGE_WIDTH = 90f
private const val EDGE_HOLD_MS = 350L

private class DockDrag(val ids: List<String>, val from: Int, val grab: Offset, start: Offset) {
    val id = ids[from]
    var finger by mutableStateOf(start)
    var settling by mutableStateOf(false)
}

internal fun dockReorderTarget(page: Int, centerX: Float, count: Int): Int {
    val pageRange = drawerPageRange(page, count, DRAWER_PINS_PER_PAGE)
    val slot = ((centerX - PIN_CENTER_X) / DRAWER_COLUMN_WIDTH).roundToInt()
    return (pageRange.first + slot).coerceIn(pageRange.first, pageRange.last)
}

@Composable
internal fun ReorderableDrawerPins(
    grid: PlayerGrid,
    pins: List<DrawerPin<DrawerApp>>,
    pager: PagerState,
    pages: Int,
    onMove: (List<String>) -> Unit,
    onPage: (Int) -> Unit,
) {
    val ids = remember(pins) { pins.map { it.identity } }
    val latestIds by rememberUpdatedState(ids)
    val latestMove by rememberUpdatedState(onMove)
    val pixelsPerUnit = with(LocalDensity.current) { grid.scale.dp.toPx() }
    var drag by remember(pager, pixelsPerUnit) { mutableStateOf<DockDrag?>(null) }
    val active = drag?.takeIf { if (it.settling) it.id in ids else it.ids == ids }
    val preview = active?.takeUnless { it.settling }
    val settling = active?.takeIf { it.settling }
    val progress = remember(settling) { Animatable(0f) }

    fun dropTarget(gesture: DockDrag): Int {
        val page = pager.currentPage.coerceAtMost(drawerPageCount(gesture.ids.size, DRAWER_PINS_PER_PAGE) - 1)
        val centerX = (gesture.finger.x - gesture.grab.x) / pixelsPerUnit
        return dockReorderTarget(page, centerX, gesture.ids.size)
    }

    fun slotCenter(index: Int): Float =
        index / DRAWER_PINS_PER_PAGE * pager.layoutInfo.pageSize +
            (PIN_CENTER_X + index % DRAWER_PINS_PER_PAGE * DRAWER_COLUMN_WIDTH) * pixelsPerUnit

    fun viewportOffset(): Float =
        (pager.currentPage + pager.currentPageOffsetFraction) * pager.layoutInfo.pageSize

    // A pin slides into the previous or next slot as the lifted center approaches it.
    fun previewCenter(index: Int, original: Int, liftedCenter: Float): Float {
        val center = slotCenter(index)
        val shifted = slotCenter(if (index > original) index - 1 else index + 1)
        val fraction = ((liftedCenter - shifted) / (center - shifted)).coerceIn(0f, 1f)
        return center + (shifted - center) * FastOutSlowInEasing.transform(fraction)
    }

    LaunchedEffect(ids) {
        if (drag != null && active == null) drag = null
    }
    LaunchedEffect(preview) {
        if (preview == null) return@LaunchedEffect
        fun edgeDirection(): Int {
            val x = preview.finger.x / pixelsPerUnit
            return when {
                x < EDGE_WIDTH -> -1
                x > DRAWER_DOCK_WIDTH - EDGE_WIDTH -> 1
                else -> 0
            }
        }
        fun availableDirection(): Int {
            val direction = edgeDirection()
            return direction.takeIf { pager.settledPage + it in 0 until pager.pageCount } ?: 0
        }
        while (drag === preview && !preview.settling && preview.ids == latestIds) {
            val direction = snapshotFlow { availableDirection() }.first { it != 0 }
            val changed = withTimeoutOrNull(EDGE_HOLD_MS) {
                snapshotFlow { availableDirection() }.first { it != direction }
            }
            if (changed == null && availableDirection() == direction &&
                drag === preview && !preview.settling && preview.ids == latestIds) {
                val next = pager.settledPage + direction
                pager.animateScrollToPage(next, animationSpec = tween(220))
            }
        }
    }
    LaunchedEffect(settling) {
        if (settling == null) return@LaunchedEffect
        val page = ids.indexOf(settling.id) / DRAWER_PINS_PER_PAGE
        val pageTurn = launch { pager.animateScrollToPage(page, animationSpec = tween(180)) }
        progress.animateTo(1f, tween(180))
        pageTurn.join()
        if (drag === settling) drag = null
    }

    // The dock owns the pointer even after its original page scrolls out of view.
    Box(Modifier.fillMaxSize().pointerInput(pager, pixelsPerUnit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (drag != null || pager.isScrollInProgress) return@awaitEachGesture
            val original = latestIds
            val page = pager.settledPage
            val range = drawerPageRange(page, original.size, DRAWER_PINS_PER_PAGE)
            val centerY = PIN_CENTER_Y * pixelsPerUnit
            if (abs(down.position.y - centerY) > DRAWER_ICON_SIZE / 2 * pixelsPerUnit) return@awaitEachGesture
            val from = range.firstOrNull {
                abs(down.position.x - (slotCenter(it) - viewportOffset())) <= DRAWER_ICON_SIZE / 2 * pixelsPerUnit
            } ?: return@awaitEachGesture
            val grab = down.position - Offset(slotCenter(from) - viewportOffset(), centerY)
            val start = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                ?: return@awaitEachGesture
            if (original != latestIds || start.id != down.id || pager.settledPage != page) return@awaitEachGesture

            val gesture = DockDrag(original, from, grab, start.position)
            drag = gesture
            try {
                val released = drag(start.id) { change ->
                    if (change.id == down.id && drag === gesture && original == latestIds) {
                        gesture.finger = change.position
                    }
                    change.consume()
                }
                if (drag === gesture && original == latestIds) {
                    val up = currentEvent.changes.firstOrNull { it.id == down.id && !it.pressed }
                    val target = if (released && up != null) {
                        gesture.finger = up.position
                        dropTarget(gesture)
                    } else {
                        from
                    }
                    gesture.settling = true
                    if (target != from) latestMove(movedRowPreview(original, from, target))
                }
            } finally {
                if (drag === gesture && !gesture.settling) drag = null
            }
        }
    }) {
        val page = pager.currentPage
        val first = maxOf(0, page - 1) * DRAWER_PINS_PER_PAGE
        val end = minOf(pins.size, (page + 2) * DRAWER_PINS_PER_PAGE)
        val liftedCenter = preview?.let { it.finger.x - it.grab.x + viewportOffset() }
        for (index in first until end) {
            val pin = pins[index]
            if (pin.identity == active?.id) continue
            key(pin.identity) {
                val targetCenter = if (preview != null && liftedCenter != null) {
                    previewCenter(index, preview.from, liftedCenter)
                } else {
                    slotCenter(index)
                }
                val center by animateFloatAsState(
                    targetCenter,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                    label = "Dock pin position",
                )
                DrawerAppIcon(pin.app, pin.app?.label ?: APP_UNAVAILABLE, Modifier
                    .offset(y = ((PIN_CENTER_Y - DRAWER_ICON_SIZE / 2) * grid.scale).dp)
                    .size((DRAWER_ICON_SIZE * grid.scale).dp)
                    .graphicsLayer {
                        translationX = center - viewportOffset() - size.width / 2
                    })
            }
        }
        if (active != null) {
            val pin = pins.first { it.identity == active.id }
            val index = ids.indexOf(active.id)
            DrawerAppIcon(pin.app, pin.app?.label ?: APP_UNAVAILABLE, Modifier
                .size((DRAWER_ICON_SIZE * grid.scale).dp)
                .graphicsLayer {
                    val fraction = progress.value
                    val center = active.finger - active.grab
                    val destinationX = slotCenter(index) - viewportOffset()
                    translationX = center.x + (destinationX - center.x) * fraction - size.width / 2
                    translationY = center.y + (PIN_CENTER_Y * pixelsPerUnit - center.y) * fraction - size.height / 2
                    scaleX = 1f + .08f * (1f - fraction)
                    scaleY = scaleX
                    shape = CircleShape
                    shadowElevation = 10f * pixelsPerUnit * (1f - fraction)
                })
        }
        DrawerDockDots(grid, page, pages, onPage, enabled = active == null)
    }
}
