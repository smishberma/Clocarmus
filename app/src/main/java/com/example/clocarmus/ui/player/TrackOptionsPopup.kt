package com.example.clocarmus.ui.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R

/** Shared browser entry; completion dismisses the retained playlist action parent as well. */
internal class TrackOptionsEntry(val open: (String) -> Unit, val active: Boolean, val completed: Int = 0)
internal val LocalTrackOptions = staticCompositionLocalOf { TrackOptionsEntry({}, false) }

@Composable
internal fun TrackOptionsPopup(grid: PlayerGrid, track: TrackMenuEntry?, onClose: () -> Unit,
    onCollections: () -> Unit, onInfo: () -> Unit, onSchedule: (Boolean) -> Unit,
    fromQueue: Boolean = false, currentOccurrence: Boolean = false, onAdd: () -> Unit = {}, onRemove: () -> Unit = {}, podcasts: Boolean = false) {
    PlayerBackButton(grid, onClose)
    val searchSize = BROWSER_SEARCH_ICON_SIZE
    Image(painterResource(R.drawable.track_search), null,
        grid.place(HEADER_ACTION_CENTER_X - searchSize / 2, VOLUME_SLIDER_CENTER_Y - searchSize / 2, searchSize, searchSize))
    CollectionsButton("Close", grid, 293f, onClick = onClose)
    GradientPanelBackground(
        grid.place(69f, 304f, 862f, 554f)
            .clip(RoundedCornerShape((56f * grid.scale).dp))
            .pointerInput(Unit) { detectTapGestures {} },
        contentScale = ContentScale.Crop
    )
    Row(grid.place(69f, 326f, 862f, 50f),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.options_info_icon), null, Modifier.size((30f * grid.scale).dp))
        Spacer(Modifier.width((18f * grid.scale).dp))
        PlayerLabel(if (podcasts) "PODCAST AUDIO OPTIONS" else "TRACK OPTIONS", Modifier.fillMaxHeight().offset(y = (-1f * grid.scale).dp), 28f * grid.scale, bold = true)
    }
    Box(grid.place(86f, 396f, 827f, 126f).clip(RoundedCornerShape((36f * grid.scale).dp)).background(Color.White))
    PlayerLabel(track?.title ?: "Track unavailable", grid.place(125f, 398f, 750f, 76f), 58f * grid.scale,
        alignment = Alignment.CenterStart, color = Color.Black, marquee = true)
    PlayerLabel(track?.let { if (podcasts) it.artist else "${it.artist} - ${it.album}" } ?: "This track is no longer in the library",
        grid.place(125f, 474f, 750f, 42f), 34f * grid.scale, alignment = Alignment.CenterStart, color = Color.Black, marquee = true)
    OptionButton(grid, "Save to playlist", 83f, 546f, track != null, onCollections)
    OptionButton(grid, "Play next", 512f, 546f, track?.available == true && !currentOccurrence) { onSchedule(false) }
    OptionButton(grid, "Add to queue", 83f, 644f, !fromQueue && track?.available == true, onAdd)
    OptionButton(grid, if (podcasts) "Stop after this file" else "Stop after this song", 512f, 644f, track?.available == true) { onSchedule(true) }
    OptionButton(grid, "Remove from queue", 83f, 742f, fromQueue, onRemove)
    OptionButton(grid, if (podcasts) "File info" else "Track info", 512f, 742f, true, onInfo)
}

@Composable
private fun OptionButton(grid: PlayerGrid, label: String, x: Float, y: Float, enabled: Boolean, action: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(grid.place(x, y, 404f, 79f).clip(RoundedCornerShape(percent = 50))
        .background(if (pressed) Color.White else Color.Transparent)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, enabled = enabled, onClick = action)) {
        if (!pressed) OptionButtonArtwork(Modifier.matchParentSize())
        PlayerLabel(label, Modifier.fillMaxSize().padding(horizontal = (28f * grid.scale).dp), 34f * grid.scale,
            alignment = Alignment.CenterStart, color = if (!enabled) Color(0xffaaaaaa) else if (pressed) Color.Black else Color.White,
            bold = false)
    }
}

@Composable
internal fun OptionButtonArtwork(modifier: Modifier) {
    Image(painterResource(R.drawable.options_track_options_button), null, modifier, contentScale = ContentScale.FillBounds)
}
