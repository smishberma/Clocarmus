package com.example.clocarmus.ui.player

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R
import kotlinx.coroutines.launch

internal val PlaybackControlPressedColor = Color(0xffff7f2a)
internal const val PLAYER_NAVIGATION_CENTER_Y = 106f
internal const val PLAYER_NAVIGATION_BUTTON_SIZE = 172f
internal const val HEADER_ACTION_CENTER_X = 856f
private const val BACK_BUTTON_TOUCH_CENTER_X = 131f
private const val BACK_ARROW_CENTER_X = 143f
private const val MENU_CATEGORY_PAGER_HEIGHT = 660f

/** Menu content on the same 1000 × 1236 grid as the player and persistent clock. */
@Composable
internal fun MenuPane(grid: PlayerGrid, page: Int, onPage: (Int) -> Unit, onBack: () -> Unit, onDestination: (String) -> Unit) {
    PlayerBackButton(grid, onBack)
    MenuSettingsButton(grid) { onDestination("Settings") }

    val pager = rememberPagerState(initialPage = page) { 2 }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { onPage(pager.currentPage) }
    // A rapid player > Menu return can reuse the outgoing crossfade composition.
    LaunchedEffect(page) {
        if (pager.currentPage != page) pager.scrollToPage(page)
    }
    HorizontalPager(pager, grid.place(0f, 214f, 1000f, MENU_CATEGORY_PAGER_HEIGHT), verticalAlignment = Alignment.Top) { index ->
        val pageGrid = PlayerGrid(1000f * grid.scale, 1236f * grid.scale)
        Box(Modifier.size((1000f * grid.scale).dp, (MENU_CATEGORY_PAGER_HEIGHT * grid.scale).dp)) {
            if (index == 0) {
                MenuCategory("All tracks", "ALL TRACKS", R.drawable.menu_all_tracks, R.drawable.menu_all_tracks_pressed, pageGrid, 171f, 20f, 183f, onDestination)
                MenuCategory("Artists", "ARTISTS", R.drawable.menu_artists, R.drawable.menu_artists_pressed, pageGrid, 508f, 20f, 183f, onDestination)
                MenuCategory("Albums", "ALBUMS", R.drawable.menu_albums, R.drawable.menu_albums_pressed, pageGrid, 856f, 20f, 183f, onDestination)
                MenuCategory("Playlists", "PLAYLISTS", R.drawable.menu_playlists, R.drawable.menu_playlists_pressed, pageGrid, 171f, 415f, 584f, onDestination)
                MenuCategory("Genres", "GENRES", R.drawable.menu_genres, R.drawable.menu_genres_pressed, pageGrid, 508f, 415f, 584f, onDestination)
                MenuCategory("Years", "YEARS", R.drawable.menu_years_icon, R.drawable.menu_years_icon,
                    pageGrid, 856f, 415f, 584f, onDestination, pressedTint = PlaybackControlPressedColor)
            } else {
                MenuCategory("Folders", "FOLDERS", R.drawable.menu_folders, R.drawable.menu_folders_pressed,
                    pageGrid, 171f, 20f, 183f, onDestination)
                MenuCategory("Filter", "FILTER", R.drawable.folder_filter_filter_icon, R.drawable.folder_filter_filter_icon,
                    pageGrid, 508f, 20f, 183f, onDestination, pressedTint = PlaybackControlPressedColor)
                MenuCategory("Podcasts", "PODCASTS", R.drawable.podcast_icon, R.drawable.podcast_icon,
                    pageGrid, 856f, 20f, 183f, onDestination, pressedTint = PlaybackControlPressedColor)
            }
        }
    }
    Row(grid.place(444f, 943f, 112f, 28f).selectableGroup()) {
        repeat(2) { index ->
            val selected = pager.currentPage == index
            Box(Modifier.weight(1f).fillMaxHeight()
                .semantics { contentDescription = "Menu page ${index + 1}" }
                .selectable(selected = selected, role = Role.Tab,
                    interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    scope.launch { pager.animateScrollToPage(index) }
                }, contentAlignment = Alignment.Center) {
                Box(Modifier.size((25f * grid.scale).dp)
                    .background(if (selected) Color.White else Color(0xFF666666), CircleShape))
            }
        }
    }
}

@Composable
private fun MenuSettingsButton(grid: PlayerGrid, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(grid.touchTarget(HEADER_ACTION_CENTER_X, VOLUME_SLIDER_CENTER_Y, 72f)
        .semantics { contentDescription = "Settings" }
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.menu_settings_button_new), null,
            Modifier.size((72f * grid.scale).dp),
            colorFilter = if (pressed) ColorFilter.tint(PlaybackControlPressedColor) else null)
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
internal fun PlayerBackButton(grid: PlayerGrid, onClick: () -> Unit) {
    val onHome = LocalPlayerHome.current?.let { it::returnToPlayer }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // Retain the dimensions of the original pill's touch target.
    val width = PLAYER_NAVIGATION_BUTTON_SIZE
    val height = width * 19.9322f / 48f
    Box(grid.place(BACK_BUTTON_TOUCH_CENTER_X - width / 2, PLAYER_NAVIGATION_CENTER_Y - height / 2, width, height)
        .semantics { contentDescription = "Back" }
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            onLongClickLabel = if (onHome != null) "Return to main player" else null,
            onLongClick = onHome, onClick = onClick), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.player_back_button_new), null,
            Modifier.offset(
                x = ((BACK_ARROW_CENTER_X - BACK_BUTTON_TOUCH_CENTER_X) * grid.scale).dp,
                y = ((VOLUME_SLIDER_CENTER_Y - PLAYER_NAVIGATION_CENTER_Y) * grid.scale).dp,
            ).size((63f * grid.scale).dp),
            colorFilter = if (pressed) ColorFilter.tint(PlaybackControlPressedColor) else null)
    }
}
