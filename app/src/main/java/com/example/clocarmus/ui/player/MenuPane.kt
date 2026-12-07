package com.example.clocarmus.ui.player

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R

internal val PlaybackControlPressedColor = Color(0xffff7f2a)
internal const val PLAYER_NAVIGATION_CENTER_X = 141f
internal const val PLAYER_NAVIGATION_CENTER_Y = 106f
internal const val PLAYER_NAVIGATION_BUTTON_SIZE = 172f

/** Menu content on the same 1000 × 1236 grid as the player and persistent clock. */
@Composable
internal fun MenuPane(grid: PlayerGrid, page: Int, onPage: (Int) -> Unit, onBack: () -> Unit, onDestination: (String) -> Unit) {
    val backSize = PLAYER_NAVIGATION_BUTTON_SIZE
    MenuAssetButton("Back", R.drawable.menu_back_button, R.drawable.menu_back_button_pressed, grid,
        PLAYER_NAVIGATION_CENTER_X - backSize / 2, PLAYER_NAVIGATION_CENTER_Y - backSize / 2,
        backSize, backSize, onBack)

    val pager = rememberPagerState(initialPage = page) { 2 }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { onPage(pager.currentPage) }
    // A rapid player > Menu return can reuse the outgoing crossfade composition.
    LaunchedEffect(page) {
        if (pager.currentPage != page) pager.scrollToPage(page)
    }
    // Categories sit 30 reference pixels above the original menu position.
    HorizontalPager(pager, grid.place(0f, 199f, 1000f, 591f), verticalAlignment = Alignment.Top) { index ->
        val pageGrid = PlayerGrid(1000f * grid.scale, 1236f * grid.scale)
        Box(Modifier.size((1000f * grid.scale).dp, (591f * grid.scale).dp)) {
            if (index == 0) {
                MenuCategory("All tracks", "ALL TRACKS", R.drawable.menu_all_tracks, R.drawable.menu_all_tracks_pressed, pageGrid, 171f, 20f, 183f, onDestination)
                MenuCategory("Artists", "ARTISTS", R.drawable.menu_artists, R.drawable.menu_artists_pressed, pageGrid, 508f, 20f, 183f, onDestination)
                MenuCategory("Albums", "ALBUMS", R.drawable.menu_albums, R.drawable.menu_albums_pressed, pageGrid, 856f, 20f, 183f, onDestination)
                MenuCategory("Playlists", "PLAYLISTS", R.drawable.menu_playlists, R.drawable.menu_playlists_pressed, pageGrid, 171f, 366f, 534f, onDestination)
                MenuCategory("Genres", "GENRES", R.drawable.menu_genres, R.drawable.menu_genres_pressed, pageGrid, 508f, 366f, 534f, onDestination)
                MenuCategory("Years", "YEARS", R.drawable.menu_years_icon, R.drawable.menu_years_icon,
                    pageGrid, 856f, 366f, 534f, onDestination)
            } else {
                MenuCategory("Folders", "FOLDERS", R.drawable.menu_folders, R.drawable.menu_folders_pressed,
                    pageGrid, 171f, 20f, 183f, onDestination)
                MenuCategory("Filter", "FILTER", R.drawable.folder_filter_filter_icon, R.drawable.folder_filter_filter_icon,
                    pageGrid, 508f, 20f, 183f, onDestination, pressedTint = PlaybackControlPressedColor)
            }
        }
    }
    repeat(2) { index ->
        Box(grid.place(444f + index * 56f, 818f, 56f, 28f)
            .semantics { contentDescription = "Menu page ${index + 1}"; selected = pager.currentPage == index }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                scope.launch { pager.animateScrollToPage(index) }
            }, contentAlignment = Alignment.Center) {
            Box(Modifier.size((25f * grid.scale).dp).background(
                if (pager.currentPage == index) Color.White else Color(0xFF666666), CircleShape))
        }
    }

    // The supplied button includes its label and vertical whitespace in a square SVG canvas.
    MenuAssetButton("Settings", R.drawable.menu_settings_button, R.drawable.menu_settings_button_pressed, grid, 286.5f, 730.5f, 427f, 427f) {
        onDestination("Settings")
    }
}

@Composable
private fun MenuCategory(destination: String, label: String, @DrawableRes asset: Int, @DrawableRes pressedAsset: Int, grid: PlayerGrid,
                         cx: Float, iconTop: Float, labelTop: Float, onDestination: (String) -> Unit, pressedTint: Color? = null) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(grid.place(cx - 145f, iconTop - 20f, 290f, labelTop - iconTop + 70f)
        .semantics(mergeDescendants = true) { contentDescription = destination }
        .clickable(interactionSource = interaction, indication = null, role = Role.Button) { onDestination(destination) }) {
        Image(painterResource(if (pressed) pressedAsset else asset), null,
            Modifier.align(Alignment.TopCenter).offset(y = (20f * grid.scale).dp).size((130f * grid.scale).dp),
            contentScale = ContentScale.Fit,
            colorFilter = if (pressed && pressedTint != null) ColorFilter.tint(pressedTint) else null)
        PlayerLabel(label, Modifier.offset(y = ((labelTop - iconTop + 10f) * grid.scale).dp)
            .size((290f * grid.scale).dp, (44f * grid.scale).dp), 34f * grid.scale, bold = true)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MenuAssetButton(label: String, @DrawableRes asset: Int, @DrawableRes pressedAsset: Int, grid: PlayerGrid,
                            x: Float, y: Float, width: Float, height: Float, onClick: () -> Unit) {
    val onHome = if (asset == R.drawable.menu_back_button) LocalPlayerHome.current?.let { { it.returnToPlayer() } } else null
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // Restrict touch targets to the visible pill rather than the SVG's transparent square.
    val visibleHeight = if (label == "Back") width * 19.9322f / 48f else width / 4f
    Box(grid.place(x, y + (height - visibleHeight) / 2, width, visibleHeight)
        .semantics { contentDescription = label }
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            onLongClickLabel = if (onHome != null) "Return to main player" else null,
            onLongClick = onHome, onClick = onClick), contentAlignment = Alignment.Center) {
        Image(painterResource(if (pressed) pressedAsset else asset), null, Modifier.requiredSize((width * grid.scale).dp, (height * grid.scale).dp),
            contentScale = ContentScale.Fit)
    }
}
