package com.example.clocarmus.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R
import kotlin.math.roundToInt

internal data class AppearanceDropdown(
    val grid: PlayerGrid,
    val title: String,
    val options: List<String>,
    val selectedIndex: Int,
    val anchor: IntOffset,
    val onDismiss: () -> Unit,
    val onSelect: (Int) -> Unit
)

internal val LocalAppearanceDropdownHost = staticCompositionLocalOf<(AppearanceDropdown?) -> Unit> { {} }

@Composable
internal fun AppearanceTypeSelector(
    grid: PlayerGrid,
    title: String,
    options: List<String>,
    selectedIndex: Int,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (Int) -> Unit
) {
    var anchor by remember { mutableStateOf(IntOffset.Zero) }
    val host = LocalAppearanceDropdownHost.current
    val select by rememberUpdatedState(onSelect)
    val expand by rememberUpdatedState(onExpandedChange)
    if (expanded) {
        DisposableEffect(anchor, grid.scale, title, options, selectedIndex, host) {
            host(AppearanceDropdown(grid, title, options, selectedIndex, anchor, { expand(false) }, { select(it) }))
            onDispose { host(null) }
        }
    }
    val shape = RoundedCornerShape((61f * grid.scale).dp)
    Box(grid.place(110f, 400f, 780f, 122f).onGloballyPositioned {
        val position = it.positionInRoot()
        anchor = IntOffset(position.x.roundToInt(), position.y.roundToInt())
    }.clip(shape).border((2.5f * grid.scale).dp, Color.White, shape)) {
        AppearanceTypeHeader(grid.scale, options[selectedIndex], expanded) { onExpandedChange(!expanded) }
    }
}

/** Render above both panes in the Activity window, retaining its focus and immersive mode. */
@Composable
internal fun AppearanceDropdownOverlay(dropdown: AppearanceDropdown) {
    val s = dropdown.grid.scale
    val anchor = dropdown.anchor
    val density = LocalDensity.current
    val shape = RoundedCornerShape((61f * s).dp)
    BackHandler(onBack = dropdown.onDismiss)
    Box(Modifier.fillMaxSize().semantics { paneTitle = dropdown.title }.pointerInput(dropdown.onDismiss) {
        detectTapGestures { dropdown.onDismiss() }
    }) {
        // Keep the shared Back control above the touch shield for long-press return.
        Box(Modifier.offset {
            IntOffset(anchor.x - with(density) { (110f * s).dp.roundToPx() },
                anchor.y - with(density) { (400f * s).dp.roundToPx() })
        }) {
            MenuAssetButton("Back", R.drawable.menu_back_button, R.drawable.menu_back_button_pressed,
                PlayerGrid(1000f * s, 1236f * s), 55f, 20f, 172f, 172f, dropdown.onDismiss)
        }
        val height = 620f + (dropdown.options.size - 3) * 97f
        Column(Modifier.offset { anchor }.size((780f * s).dp, (height * s).dp).clip(shape)
            .background(Color.Black).border((2.5f * s).dp, Color.White, shape)
            .pointerInput(Unit) { detectTapGestures {} }) {
            AppearanceTypeHeader(s, dropdown.options[dropdown.selectedIndex], true, dropdown.onDismiss)
            Spacer(Modifier.height((8f * s).dp))
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                dropdown.options.forEachIndexed { index, label ->
                    val selected = index == dropdown.selectedIndex
                    Row(Modifier.fillMaxWidth().height((97f * s).dp)
                        .clip(RoundedCornerShape((8f * s).dp))
                        .background(if (selected) Color(0xff333333) else Color.Transparent)
                        .selectable(selected, role = Role.RadioButton) {
                            dropdown.onSelect(index)
                            dropdown.onDismiss()
                        }.padding(horizontal = (55f * s).dp), verticalAlignment = Alignment.CenterVertically) {
                        PlayerLabel(label, Modifier.weight(1f).fillMaxHeight(), 40f * s, Alignment.CenterStart)
                        Image(painterResource(if (selected) R.drawable.settings_radio_button_active else R.drawable.settings_radio_button_inactive),
                            null, Modifier.size((40f * s).dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceTypeHeader(s: Float, label: String, expanded: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().height((122f * s).dp)
        .clickable(role = Role.Button, onClick = onToggle)
        .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
        .padding(horizontal = (55f * s).dp), verticalAlignment = Alignment.CenterVertically) {
        PlayerLabel(label,
            Modifier.weight(1f).fillMaxHeight(), 40f * s, Alignment.CenterStart)
        Image(painterResource(R.drawable.settings_drop_down), null, Modifier.size((34f * s).dp, (20f * s).dp))
    }
}
