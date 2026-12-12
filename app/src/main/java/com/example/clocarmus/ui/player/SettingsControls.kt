package com.example.clocarmus.ui.player

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R

internal class SettingsShortcut(initiallyOpen: Boolean) {
    var open by mutableStateOf(initiallyOpen)
    var root: LayoutCoordinates? = null
    var buttonBounds = Rect.Zero
    var rescanBounds = Rect.Zero

    fun dismissOutside(position: Offset) {
        val rootPosition = root?.takeIf { it.isAttached }?.localToRoot(position) ?: return
        if (rootPosition !in buttonBounds && rootPosition !in rescanBounds) open = false
    }
}

@Composable
internal fun SettingsShortcutButton(grid: PlayerGrid, shortcut: SettingsShortcut) {
    Box(
        grid.touchTarget(852f, VOLUME_SLIDER_CENTER_Y, 92f)
            .onGloballyPositioned { shortcut.buttonBounds = it.boundsInRoot() }
            .semantics { contentDescription = "Settings shortcuts" }
            .toggleable(value = shortcut.open, role = Role.Button) { shortcut.open = it },
        contentAlignment = Alignment.Center,
    ) {
        val icon = if (shortcut.open) R.drawable.drawer_app_drawer_menu_active else R.drawable.drawer_app_drawer_menu
        Image(painterResource(icon), null, Modifier.size(((if (shortcut.open) 71f else 44f) * grid.scale).dp))
    }
}

@Composable
internal fun SettingsHeading(grid: PlayerGrid, label: String, @DrawableRes icon: Int) {
    val s = grid.scale
    Row(
        grid.place(55f, 162f, 890f, 62f),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(icon), null, Modifier.size((43f * s).dp))
        Spacer(Modifier.width((43f * s).dp))
        PlayerLabel(label, Modifier.fillMaxHeight(), 40f * s, bold = true)
    }
}

@Composable
internal fun SettingsAction(
    label: String,
    scale: Float,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    height: Float = 122f,
    rounded: Boolean = true,
    navigates: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(percent = if (rounded) 50 else 0)
    val inset = when {
        !rounded -> 68f
        icon != null -> 50f
        else -> 37f
    }
    val foreground = if (pressed) Color.Black else if (enabled) Color.White else Color.Gray
    Row(
        modifier.fillMaxWidth().height((height * scale).dp)
            .clip(shape).background(if (pressed) Color.White else Color(0xff333333))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled,
                role = Role.Button, onClick = onClick)
            .padding(horizontal = (inset * scale).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(painterResource(icon), null, Modifier.size(((if (rounded) 48f else 43f) * scale).dp), colorFilter = ColorFilter.tint(foreground))
            Spacer(Modifier.width(((if (rounded) 43f else 54f) * scale).dp))
        }
        PlayerLabel(label, Modifier.weight(1f).fillMaxHeight(), 48f * scale, Alignment.CenterStart, color = foreground)
        if (navigates) {
            Image(painterResource(R.drawable.settings_button_forward_settings), null,
                Modifier.padding(start = (25f * scale).dp).size((18f * scale).dp, (33f * scale).dp),
                colorFilter = ColorFilter.tint(foreground))
        }
    }
}

@Composable
internal fun SettingsFolderCard(
    name: String,
    location: String,
    scale: Float,
    canEdit: Boolean,
    marquee: Boolean,
    onRemove: () -> Unit,
    onRescan: () -> Unit,
    onPermissions: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .border((7f * scale).dp, Color.Gray, RoundedCornerShape((53f * scale).dp))
            .padding(horizontal = (58f * scale).dp, vertical = (32f * scale).dp),
    ) {
        PlayerLabel(name, Modifier.fillMaxWidth().height((54f * scale).dp), 40f * scale, Alignment.CenterStart,
            bold = true, marquee = marquee)
        PlayerLabel(location, Modifier.fillMaxWidth().height((43f * scale).dp), 32f * scale, Alignment.CenterStart,
            marquee = marquee)
        Spacer(Modifier.height((43f * scale).dp))
        Row(horizontalArrangement = Arrangement.spacedBy((48f * scale).dp)) {
            FolderCardAction("Remove", scale, Modifier.weight(1f), Color(0xff650000), canEdit, onRemove)
            FolderCardAction("Rescan", scale, Modifier.weight(1f), Color(0xff333333), true, onRescan)
            FolderCardAction("Permissions", scale, Modifier.weight(1f), Color(0xff333333), canEdit, onPermissions)
        }
    }
}

@Composable
private fun FolderCardAction(
    label: String,
    scale: Float,
    modifier: Modifier,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    PlayerLabel(
        label,
        modifier.height((72f * scale).dp).clip(RoundedCornerShape(percent = 50)).background(color)
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick),
        30f * scale, color = if (enabled) Color.White else Color.Gray,
    )
}
