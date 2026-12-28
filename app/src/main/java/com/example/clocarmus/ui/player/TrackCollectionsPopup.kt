package com.example.clocarmus.ui.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.clocarmus.ClocarmusApplication
import com.example.clocarmus.R
import com.example.clocarmus.library.PortablePlaylistEdit

@Composable
internal fun TrackCollectionsPopup(
    grid: PlayerGrid, membership: PlaylistMembershipIndex?, track: String,
    onToggle: (String) -> Unit, onCreate: () -> Unit, onClose: () -> Unit,
    current: Boolean,
    portableActions: PortablePlaylistActions? = null
) {
    CollectionsButton("Create playlist", grid, 55f, onClick = onCreate)
    CollectionsButton("Close", grid, 511f, onClick = onClose)
    // The panel consumes blank-space taps; the covered player controls are also absent.
    GradientPanelBackground(grid.place(51f, 304f, 893f, 759f).pointerInput(Unit) { detectTapGestures {} })
    Image(painterResource(R.drawable.collections_playlist_button_untoggled), null, grid.place(287f, 316f, 82f, 82f))
    PlayerLabel("ADD/REMOVE TO", grid.place(378f, 330f, 400f, 55f), 40f * grid.scale,
        alignment = Alignment.CenterStart, bold = true)
    val scroll = rememberLazyListState()
    if (membership == null) return
    val custom = membership.sortedCustom
    val files = membership.inputs.files
    val empty = custom.isEmpty() && files.isEmpty()
    val density = LocalDensity.current
    val geometry = remember(custom.size, files.size, density, grid.scale) {
        fun px(height: Float) = with(density) { (height * grid.scale).dp.roundToPx() }
        val heights = IntArray(custom.size + files.size + 2)
        heights[0] = px(100f) + px(41f) + px(3f) + px(49f)
        heights.fill(px(102f), 1, 1 + custom.size)
        heights.fill(px(109f), 1 + custom.size, heights.lastIndex)
        heights[heights.lastIndex] = px(if (empty) 340f else 38f)
        BrowserListGeometry(heights, gap = 0)
    }
    LazyColumn(grid.place(110f, 414f, 733f, 577f), state = scroll) {
        item(key = FAVORITES) {
            CollectionMembershipRow(grid, "Favorites", track in membership.favorites, true,
                enabled = current) { onToggle(FAVORITES) }
            Spacer(Modifier.height((41f * grid.scale).dp))
            Box(Modifier.fillMaxWidth().height((3f * grid.scale).dp).background(Color.White))
            Spacer(Modifier.height((49f * grid.scale).dp))
        }
        items(custom, key = { it.id }) { playlist ->
            CollectionMembershipRow(grid, playlist.name, membership.contains(playlist, track), false,
                enabled = current) { onToggle(playlist.id) }
        }
        items(files, key = { it.id }) { playlist ->
            val index = membership.lastIndex(playlist, track)
            CollectionMembershipRow(
                grid, playlist.name, checked = index >= 0, favorite = false,
                fileCaption = playlist.fileCaption(portableActions?.folders.orEmpty()),
                enabled = current && playlist.available && !playlist.interruptedWrite &&
                    portableActions?.busy == false
            ) {
                portableActions?.submit(
                    if (index >= 0) PortablePlaylistEdit.Remove(playlist, index)
                    else PortablePlaylistEdit.Add(playlist, track)
                )
            }
        }
        item {
            if (empty) {
                PlayerLabel("No custom playlists", Modifier.fillMaxWidth().offset(x = (20f * grid.scale).dp)
                    .height((340f * grid.scale).dp), 46f * grid.scale, bold = true, color = Color(0xffb3b3b3))
            } else Spacer(Modifier.height((38f * grid.scale).dp))
        }
    }
    val viewport = with(density) { (577f * grid.scale).dp.roundToPx() }
    BrowserScrollbar(grid, scroll, geometry, viewport, emptyList(), "Manage playlists",
        top = 441f, showAlphabetIndicator = false, height = 550f, centerX = 919f)
}

@Composable
private fun CollectionMembershipRow(
    grid: PlayerGrid, name: String, checked: Boolean, favorite: Boolean,
    fileCaption: String? = null, enabled: Boolean = true, onToggle: () -> Unit
) {
    val height = when {
        favorite -> 100f
        fileCaption != null -> 109f
        else -> 102f
    }
    Row(Modifier.fillMaxWidth().height((height * grid.scale).dp)
        .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
        .semantics { contentDescription = fileCaption ?: name }, verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(when {
            !checked -> R.drawable.collections_checkbox_inactive
            favorite -> R.drawable.collections_checkbox_favorites_active
            else -> R.drawable.collections_checkbox_active
        }), null, Modifier.size((48f * grid.scale).dp), contentScale = ContentScale.Fit)
        Spacer(Modifier.width((20f * grid.scale).dp))
        Box(Modifier.size((48f * grid.scale).dp), contentAlignment = Alignment.Center) {
            if (favorite) Image(painterResource(R.drawable.playlist_favorites), null, Modifier.fillMaxSize())
            if (fileCaption != null) Image(painterResource(R.drawable.playlist_file), null, Modifier.size((34f * grid.scale).dp))
        }
        Spacer(Modifier.width((18f * grid.scale).dp))
        Column(Modifier.weight(1f)) {
            PlayerLabel(name, Modifier.fillMaxWidth().height((68f * grid.scale).dp), 58f * grid.scale,
                alignment = Alignment.CenterStart, marquee = true)
            if (fileCaption != null) {
                PlayerLabel(fileCaption,
                    Modifier.fillMaxWidth().height((35f * grid.scale).dp), 28f * grid.scale,
                    alignment = Alignment.CenterStart, marquee = true, color = Color(0xffaaaaaa))
            }
        }
    }
}

@Composable
internal fun GradientPanelBackground(
    modifier: Modifier, contentScale: ContentScale = ContentScale.FillBounds,
    alignment: Alignment = Alignment.Center
) {
    val application = LocalContext.current.applicationContext as ClocarmusApplication
    val artwork by application.gradientPanelArtwork.collectAsState()
    val bitmap = artwork
    val surface = if (bitmap == null) Modifier.background(Color(0xff333333), RoundedCornerShape(percent = 10))
        else Modifier
    // Keep the touch target mounted while the background changes.
    Box(modifier.then(surface)) {
        if (bitmap != null) {
            Image(bitmap, null, Modifier.matchParentSize(), alignment = alignment, contentScale = contentScale)
        }
    }
}

@Composable
internal fun CroppedGradientPanelBackground(modifier: Modifier) {
    // Keep the upper-right highlight and crop out the source panel's rounded corners.
    GradientPanelBackground(modifier, contentScale = ContentScale.Crop,
        alignment = BiasAlignment(horizontalBias = 0f, verticalBias = -0.7f))
}

@Composable
internal fun CollectionsButton(
    label: String, grid: PlayerGrid, x: Float, y: Float = 169f,
    originalArtwork: Boolean = false, onClick: () -> Unit
) {
    PanelButton(label.uppercase(java.util.Locale.ROOT), grid.place(x, y, 419f, 113f),
        36f * grid.scale,
        restingArtwork = if (originalArtwork) R.drawable.collections_button_unpressed else R.drawable.collections_panel_button_unpressed,
        pressedArtwork = if (originalArtwork) R.drawable.collections_button_pressed else R.drawable.collections_panel_button_pressed,
        onClick = onClick)
}

@Composable
internal fun PanelButton(
    label: String, modifier: Modifier, textSize: Float,
    restingArtwork: Int, pressedArtwork: Int, onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val artwork = if (pressed) pressedArtwork else restingArtwork
    Box(modifier.clip(RoundedCornerShape(percent = 50))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)) {
        Image(painterResource(artwork), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        PlayerLabel(label, Modifier.fillMaxSize(), textSize, bold = true)
    }
}
