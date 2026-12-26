package com.example.clocarmus.ui.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R
import com.example.clocarmus.library.FilterFolder
import com.example.clocarmus.library.FolderFilter

@Composable
internal fun FolderFilterPane(
    grid: PlayerGrid,
    filter: FolderFilter,
    folders: List<FilterFolder>,
    saving: Boolean,
    onChange: (FolderFilter) -> Unit,
    onBack: () -> Unit
) {
    val scale = grid.scale
    val editable = filter.enabled && !saving
    val hasSource = filter.source != null
    val opacity = if (filter.enabled) 1f else 0.5f
    var expanded by rememberSaveable(filter.source) { mutableStateOf(ArrayList(listOfNotNull(filter.source))) }
    val opened = remember(expanded) { expanded.toSet() }
    val children = remember(folders) {
        folders.groupBy { it.entry.parent }.mapValues { (_, entries) ->
            entries.sortedWith { a, b ->
                naturalNameCompare(a.entry.name, b.entry.name).takeIf { it != 0 } ?: a.entry.id.compareTo(b.entry.id)
            }
        }
    }
    val rows = remember(children, opened) {
        buildList {
            fun visit(parent: String?) {
                children[parent].orEmpty().forEach { folder ->
                    add(folder)
                    if (folder.entry.id in opened) visit(folder.entry.id)
                }
            }
            visit(null)
        }
    }

    PlayerBackButton(grid, onBack)
    AssetButton("Deselect all", R.drawable.folder_filter_deselect_all_icon, grid, 846f, 104f, 64f,
        enabled = hasSource && !saving) { onChange(filter.checkBranch(emptyList(), false)) }

    Row(grid.place(60f, 161f, 880f, 57f), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.folder_filter_filter_icon), null, Modifier.size((45f * scale).dp))
        Spacer(Modifier.width((16f * scale).dp))
        PlayerLabel("FILTER", Modifier.fillMaxHeight(), 40f * scale, bold = true)
    }
    val enableInteraction = remember { MutableInteractionSource() }
    val enablePressed by enableInteraction.collectIsPressedAsState()
    Box(grid.place(55f, 251f, 816f, 130f).clip(RoundedCornerShape(percent = 50))
        .background(if (enablePressed) Color.White else Color.Transparent)
        .toggleable(filter.enabled, interactionSource = enableInteraction, indication = null,
            enabled = hasSource && !saving, role = Role.Switch) { onChange(filter.copy(enabled = it)) }) {
        CroppedGradientPanelBackground(Modifier.matchParentSize().alpha(if (enablePressed) 0f else 1f))
        Row(Modifier.fillMaxSize().padding(horizontal = (45f * scale).dp).alpha(if (enablePressed) 1f else opacity),
            verticalAlignment = Alignment.CenterVertically) {
            PlayerLabel("Enable", Modifier.weight(1f).fillMaxHeight(), 38f * scale, Alignment.CenterStart,
                color = if (enablePressed) Color.Black else Color.White)
            Image(painterResource(if (filter.enabled) R.drawable.settings_toggle_on else R.drawable.settings_toggle_off),
                null, Modifier.size((78f * scale).dp, (50f * scale).dp),
                colorFilter = if (enablePressed) ColorFilter.tint(Color.Black) else null)
        }
    }

    if (rows.isEmpty()) {
        PlayerLabel("Add a music folder in Settings", grid.place(55f, 409f, 816f, 126f),
            38f * scale, color = Color(0xffaaaaaa))
    }
    val scroll = rememberLazyListState()
    Box(Modifier.fillMaxSize().alpha(opacity)) {
        LazyColumn(grid.place(55f, 399f, 840f, 625f), state = scroll) {
            items(rows, key = { it.entry.id }) { (folder, path) ->
                val id = folder.id
                val checked = filter.checked(path.directories)
                val canExpand = children[id].orEmpty().isNotEmpty()
                val isExpanded = id in opened
                Row(Modifier.fillMaxWidth().height((137f * scale).dp)
                    .padding(start = (path.directories.size.coerceAtMost(5) * 82f * scale).dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val expand = if (canExpand) Modifier.semantics {
                        stateDescription = if (isExpanded) "Expanded" else "Collapsed"
                    }.clickable(enabled = editable, role = Role.Button) {
                        val next = if (isExpanded) opened - id else opened + id
                        expanded = ArrayList(next)
                    } else Modifier
                    Row(Modifier.weight(1f).fillMaxHeight().then(expand), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width((86f * scale).dp), contentAlignment = Alignment.CenterStart) {
                            if (canExpand) Image(painterResource(R.drawable.folder_filter_expander_icon), null,
                                Modifier.size((46f * scale).dp).rotate(if (isExpanded) 0f else -90f),
                                colorFilter = ColorFilter.tint(Color.Cyan))
                        }
                        PlayerLabel(folder.name, Modifier.weight(1f).fillMaxHeight(), 56f * scale,
                            Alignment.CenterStart, marquee = true)
                    }
                    Box(Modifier.width((96f * scale).dp).fillMaxHeight().semantics {
                        contentDescription = "Include ${folder.name}"
                    }.toggleable(checked, enabled = editable, role = Role.Checkbox) {
                        onChange(filter.checkBranch(path.directories, it))
                    }, contentAlignment = Alignment.Center) {
                        Image(painterResource(if (checked) R.drawable.collections_checkbox_active
                            else R.drawable.collections_checkbox_inactive), null, Modifier.size((48f * scale).dp))
                    }
                }
            }
        }
        val density = LocalDensity.current
        QueueScrollbar(grid, scroll, with(density) { (137f * scale).dp.roundToPx().toFloat() },
            with(density) { (625f * scale).dp.roundToPx().toFloat() }, rows.map { it.entry.name },
            showAlphabetIndicator = false, label = "Folder filter", top = 312f)
    }
}
