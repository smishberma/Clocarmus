package com.example.clocarmus.ui.player

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.clocarmus.ui.ClocarmusAlertDialog as AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.example.clocarmus.ui.theme.InterFontFamily
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.clocarmus.ClocarmusApplication
import com.example.clocarmus.MainActivity
import com.example.clocarmus.R
import com.example.clocarmus.library.LibraryScanDialog
import com.example.clocarmus.ui.startup.*

private val settingsCategories = linkedMapOf(
    "Library" to R.drawable.settings_library_icon,
    "Playback" to R.drawable.settings_playback_icon,
    "Screen" to R.drawable.settings_screen_icon,
    "Theme" to R.drawable.settings_themes_icon,
    "Advanced" to R.drawable.settings_advanced_icon,
    "About" to R.drawable.settings_about_icon,
)

private val themeDestinations = linkedMapOf(
    "Background" to R.drawable.settings_background_icon,
    "Clock" to R.drawable.settings_clock_icon,
    "Divider" to R.drawable.settings_divider_icon,
)

@Composable
internal fun SettingsPane(grid: PlayerGrid, settings: PlayerSettings, onChange: (PlayerSettings) -> Unit,
                          onExit: () -> Unit, shortcut: SettingsShortcut, preview: String? = null,
                          onLibrariesRemoved: suspend () -> Unit = {}) {
    var page by rememberSaveable { mutableStateOf(when (preview) {
        "settings-library" -> "Library"
        "settings-manage" -> "Manage"
        "settings-playback" -> "Playback"
        "settings-screen" -> "Screen"
        "settings-theme" -> "Theme"
        "settings-advanced-disabled", "settings-advanced-enabled" -> "Advanced"
        "settings-about" -> "About"; "settings-developer" -> "Developer"; "settings-donate" -> "Donate";
        "settings-background-solid", "settings-background-gradient" -> "Customize background";
        "settings-folders" -> "Manage folders"; "settings-background", "settings-background-expanded" -> "Background"
        "settings-clock" -> "Clock"
        "settings-clock-vertical", "settings-clock-lcd", "settings-clock-dotmatrix", "settings-clock-classic" -> "Customize clock"
        "settings-divider-dotted", "settings-divider-squiggly", "settings-divider-beam", "settings-divider", "settings-divider-animated" -> "Divider"; else -> "Settings"
    }) }
    var expandedAppearance by rememberSaveable {
        mutableStateOf(if (preview == "settings-background-expanded") "Background" else null)
    }
    var prompt by rememberSaveable { mutableStateOf<String?>(null) }
    val home = LocalPlayerHome.current
    var homeExitPage by remember { mutableStateOf<String?>(null) }
    DisposableEffect(home) {
        val unregister = home?.registerCancellation {
            // Reset the saved entry page while keeping the actual outgoing page visible.
            homeExitPage = page
            page = "Settings"
            shortcut.open = false
            prompt = null
            expandedAppearance = null
        }
        onDispose { unregister?.invoke() }
    }
    val folderScroll = rememberLazyListState()
    val solidPresetScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
    val gradientPresetScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
    val privacyScroll = rememberLazyListState()
    val licensesScroll = rememberLazyListState()
    val context = LocalContext.current
    val versionName = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    val sources = rememberSourceManagement(OnboardingState(), preview != null)
    SourceManagementError(sources)
    val repository = remember(context) { (context.applicationContext as ClocarmusApplication).library }
    val owner = context.applicationContext as ClocarmusApplication
    val selectPodcastDirectory = rememberPodcastDirectoryPicker {}
    if (prompt == "podcast-directory") {
        val directory = owner.podcastDirectory
        val snapshot = if (directory != null) owner.podcastLibrary.state.collectAsState().value else null
        AlertDialog(onDismissRequest = { prompt = null }, title = { Text("Podcast directory") },
            text = { Column {
                Text(directory?.name ?: "No podcast directory selected")
                when {
                    snapshot?.summary?.running == true -> Text("Scanning podcasts…")
                    snapshot?.summary?.incomplete == true -> Text("Podcast directory unavailable or partially scanned")
                }
                TextButton(onClick = selectPodcastDirectory) {
                    Text(if (directory == null) "Select directory" else "Change directory")
                }
                TextButton(enabled = directory != null, onClick = { owner.podcastLibrary.refresh() }) { Text("Rescan") }
            } }, confirmButton = { TextButton(onClick = { prompt = null }) { Text("Close") } })
    }
    fun rescan(source: String? = null) {
        if (preview == null) {
            repository.refresh(source)
            prompt = "scan"
        }
    }
    if (prompt == "scan") LibraryScanDialog { prompt = null }
    if (prompt == "real-exclusions") ExclusionsDialog(sources.state, { prompt = null }, { sources.save(it) })
    if (prompt == "real-reset" || prompt?.startsWith("content:") == true) {
        val target = prompt!!
        AlertDialog(onDismissRequest = { if (!sources.busy) prompt = null },
            title = { Text(if (target == "real-reset") "Remove all libraries?" else "Remove folder?") },
            text = { Text(if (target == "real-reset") "Remove sources, exclusions and music memberships, and stop and clear the queue. Empty custom playlists and appearance settings are kept. Music files are kept."
                else "Remove this source and its exclusions. Tracks no longer covered by another source will be removed from the library, playlists, Favorites and history. Music files are kept.") },
            confirmButton = { TextButton(enabled = !sources.busy, onClick = {
                val next = if (target == "real-reset") sources.state.copy(folders = emptyList(), exclusions = emptySet(), resetPending = true) else sources.state.remove(target)
                sources.save(next) {
                    if (target == "real-reset") {
                        onLibrariesRemoved()
                        sources.state = sources.state.copy(resetPending = false)
                    }
                    prompt = null
                }
            }) { Text("Remove") } },
            dismissButton = { TextButton(enabled = !sources.busy, onClick = { prompt = null }) { Text("Cancel") } })
    }
    val launcher = (context as? MainActivity)?.launcher
    val back = {
        if (shortcut.open) shortcut.open = false
        else if (expandedAppearance != null) expandedAppearance = null
        else if (page == "Settings") onExit() else page = when (page) {
            "Customize divider" -> "Divider"
            "Customize background" -> "Background"
            "Customize clock" -> "Clock"
            "Exclusions" -> "Manage folders"
            "Manage folders" -> "Manage"
            "Manage" -> "Library"
            in themeDestinations -> "Theme"
            "Privacy policy", "Open source licenses", "Developer" -> "About"
            "Donate" -> "Developer"
            else -> "Settings"
        }
    }
    BackHandler(onBack = back)
    PlayerBackButton(grid, back)
    if (page == "Settings" && homeExitPage == null) SettingsShortcutButton(grid, shortcut)
    val s = grid.scale
    @Composable fun heading(text: String, cyan: Boolean = true, inset: Float = 27f) {
        SettingsSectionHeading(text, s, cyan, inset)
    }
    @Composable fun gap(height: Float) { Spacer(Modifier.height((height * s).dp)) }
    @Composable fun description(text: String) {
        Text(text, color = Color.White, fontFamily = InterFontFamily, fontSize = (28f * s).sp,
            modifier = Modifier.padding(horizontal = (36f * s).dp))
    }
    @Composable fun toggle(text: String, value: Boolean, inset: Float = 27f, enabled: Boolean = true, change: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().height((83f * s).dp).alpha(if (enabled) 1f else 0.4f).toggleable(value, enabled = enabled, role = Role.Switch, onValueChange = change)
            .padding(horizontal = (inset * s).dp), verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val density = LocalDensity.current
                val measured = rememberTextMeasurer().measure(text, TextStyle(fontFamily = InterFontFamily, fontSize = (40f * s).sp)).size.width
                val fit = minOf(1f, with(density) { maxWidth.toPx() } / measured.coerceAtLeast(1))
                PlayerLabel(text, Modifier.fillMaxSize(), 40f * s * fit, Alignment.CenterStart)
            }
            Spacer(Modifier.width((20f * s).dp))
            Image(painterResource(if (value) R.drawable.settings_toggle_on else R.drawable.settings_toggle_off), null,
                Modifier.size((78f * s).dp, (50f * s).dp))
        }
    }
    @Composable fun choice(text: String, selected: Boolean, color: Color = Color.Transparent, height: Float = 94f,
                           gradientAsset: Int? = null, onClick: () -> Unit) {
        Box(Modifier.fillMaxWidth().height((height * s).dp).clip(RoundedCornerShape(percent = 50))
            .background(color).then(if (color == Color.Transparent || selected) Modifier.border((2.5f * s).dp, Color.White, RoundedCornerShape(percent = 50)) else Modifier)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)) {
            gradientAsset?.let { Image(painterResource(it), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds) }
            Row(Modifier.fillMaxSize().padding(horizontal = (55f * s).dp), verticalAlignment = Alignment.CenterVertically) {
                PlayerLabel(text, Modifier.weight(1f).fillMaxHeight(), 40f * s, Alignment.CenterStart)
                Image(painterResource(if (selected) R.drawable.settings_radio_button_active else R.drawable.settings_radio_button_inactive), null,
                    Modifier.size((40f * s).dp))
            }
        }
    }
    PlayerPaneCrossfade(homeExitPage ?: page) { shownPage ->
        val headingIcon = settingsCategories[shownPage] ?: themeDestinations[shownPage.removePrefix("Customize ").replaceFirstChar(Char::uppercase)]
            ?: when (shownPage) {
                "Settings" -> R.drawable.menu_settings_button_new
                "Manage" -> R.drawable.settings_manage_icon
                "Manage folders" -> R.drawable.folder_folder_icon
                "Developer", "Donate" -> R.drawable.settings_about_icon
                else -> null
            }
        if (headingIcon != null) {
            val title = when {
                shownPage != "Settings" -> shownPage.replaceFirstChar(Char::uppercase)
                shortcut.open -> "SHORTCUTS"
                else -> "SETTINGS"
            }
            SettingsHeading(grid, title, headingIcon)
        }
        if (shownPage == "Settings") {
            if (shortcut.open) {
                SettingsAction("Rescan now", s, grid.place(50f, 270f, 900f, 122f)
                    .onGloballyPositioned { shortcut.actionBounds = it.boundsInRoot() },
                    icon = R.drawable.settings_rescan_now_icon, backgroundAlpha = SETTINGS_BUTTON_BACKGROUND_ALPHA) {
                    shortcut.open = false
                    rescan()
                }
            } else {
                Column(grid.place(36f, 256f, 932f, 768f).clip(RoundedCornerShape((106f * s).dp))) {
                    settingsCategories.entries.forEachIndexed { index, (category, icon) ->
                        if (index > 0) gap(8f)
                        SettingsAction(category, s, icon = icon, height = if (index == 0) 132f else 119f,
                            rounded = false, backgroundColor = Color(0xff33334c),
                            backgroundAlpha = SETTINGS_BUTTON_BACKGROUND_ALPHA) { page = category }
                    }
                }
            }
        } else if (shownPage == "Library" || shownPage == "Manage" || shownPage == "Theme") {
            Column(grid.place(50f, 277f, 900f, 660f), verticalArrangement = Arrangement.spacedBy((22f * s).dp)) {
                when (shownPage) {
                    "Library" -> {
                        SettingsAction("Rescan now", s, icon = R.drawable.settings_rescan_now_icon) { rescan() }
                        SettingsAction("Manage", s, icon = R.drawable.settings_manage_icon, navigates = true) {
                            page = "Manage"
                        }
                    }
                    "Manage" -> {
                        SettingsAction("View scan status", s, icon = R.drawable.settings_scan_status_icon, navigates = true) {
                            if (preview == null) prompt = "scan"
                        }
                        SettingsAction("Manage folders", s, icon = R.drawable.folder_folder_icon, navigates = true) {
                            page = "Manage folders"
                        }
                        SettingsAction("Podcast directory", s, icon = R.drawable.podcast_icon, navigates = true) {
                            if (preview == null) prompt = "podcast-directory"
                        }
                    }
                    "Theme" -> themeDestinations.forEach { (destination, icon) ->
                        SettingsAction(destination, s, icon = icon, navigates = true) { page = destination }
                    }
                }
            }
        } else if (shownPage == "Playback" || shownPage == "Screen") {
            Column(grid.place(60f, 251f, 880f, 610f)) {
                if (shownPage == "Playback") {
                    toggle("Allow music auto-playback on start", settings.autoplay) { onChange(settings.copy(autoplay = it)) }
                } else {
                    toggle("Show status bar", settings.statusBar) { onChange(settings.copy(statusBar = it)) }
                    gap(12f)
                    toggle("Hide 'Year' from main-player screen", settings.hidePlayerYear) { onChange(settings.copy(hidePlayerYear = it)) }
                    gap(12f)
                    toggle("Disable buttons fade out in main player", settings.disableFade) { onChange(settings.copy(disableFade = it)) }
                    gap(12f)
                    toggle("Enable inactivity screen dimming", settings.inactivityScreenDimming) {
                        onChange(settings.copy(inactivityScreenDimming = it))
                    }
                    gap(48f)
                    Spacer(Modifier.fillMaxWidth().padding(horizontal = (27f * s).dp).height((3f * s).dp)
                        .background(Color.Gray))
                    gap(45f)
                    toggle("Change to right-hand drive (RHD)", settings.rightHandDrive) { onChange(settings.copy(rightHandDrive = it)) }
                }
            }
        } else if (shownPage == "Advanced") {
            val isDefault = when (preview) {
                "settings-advanced-enabled" -> true
                "settings-advanced-disabled" -> false
                else -> launcher?.isDefault == true
            }
            val launcherEnabled = if (preview in setOf("settings-advanced-enabled", "settings-advanced-disabled")) {
                isDefault
            } else launcher?.enabled == true
            Column(grid.place(50f, 251f, 900f, 773f).verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape((40f * s).dp))) {
                    CroppedGradientPanelBackground(Modifier.matchParentSize().alpha(SETTINGS_BUTTON_BACKGROUND_ALPHA))
                    Column(Modifier.fillMaxWidth().padding(vertical = (22f * s).dp)) {
                        toggle("Launcher mode", launcherEnabled, inset = 36f) { if (preview == null) launcher?.toggle(it) }
                        description("Make Clocarmus behave as a launcher for persistent app boot.")
                    }
                }
                gap(18f)
                Row(Modifier.fillMaxWidth().height((100f * s).dp).padding(horizontal = (43f * s).dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(if (isDefault) R.drawable.settings_default_home_icon_enabled
                        else R.drawable.settings_default_home_icon_disabled), null, Modifier.size((53f * s).dp))
                    Spacer(Modifier.width((30f * s).dp))
                    PlayerLabel(if (isDefault) "Clocarmus is default home" else "Clocarmus is not default home",
                        Modifier.fillMaxHeight(), 38f * s)
                }
                if (preview == null && launcher?.pendingDisable == true) {
                    description("Choose another Home app to finish disabling Launcher mode.")
                }
                gap(30f)
                SettingsAction("Open Home app options", s, icon = R.drawable.settings_open_home_options_icon) {
                    if (preview == null) launcher?.chooseHome()
                }
                gap(24f)
                toggle("Open app after boot", settings.openAfterBoot, enabled = !isDefault) {
                    onChange(settings.copy(openAfterBoot = it))
                }
                description(if (isDefault) "Android opens the selected Home app independently of this setting."
                    else "Attempts to open Clocarmus after boot while keeping your current launcher. Unlike Launcher mode, it won’t replace your Home screen.")
            }
        } else if (shownPage == "About") {
            Image(painterResource(R.drawable.about_banner), "Clocarmus", grid.place(80f, 242f, 840f, 420f),
                contentScale = ContentScale.Fit)
            PlayerLabel("Version $versionName", grid.place(68f, 668f, 864f, 45f), 32f * s)
            Column(grid.place(68f, 732f, 864f, 316f), verticalArrangement = Arrangement.spacedBy((16f * s).dp)) {
                SettingsAction("Developer", s, height = 94f, navigates = true) { page = "Developer" }
                SettingsAction("Privacy policy", s, height = 94f, navigates = true) { page = "Privacy policy" }
                SettingsAction("Open source licenses", s, height = 94f, navigates = true) { page = "Open source licenses" }
            }
        } else if (shownPage == "Developer") {
            DeveloperPane(grid) { page = "Donate" }
        } else if (shownPage == "Donate") {
            DonationPane(grid) { page = "Developer" }
        } else if (shownPage == "Privacy policy" || shownPage == "Open source licenses") {
            AboutDocumentPane(grid, shownPage,
                if (shownPage == "Privacy policy") "about/privacy_policy.txt" else "about/open_source_licenses.txt",
                if (shownPage == "Privacy policy") privacyScroll else licensesScroll)
        } else if (shownPage in setOf("Background", "Clock", "Divider")) {
            val typeLabel = "$shownPage type"
            PlayerLabel(typeLabel, grid.place(95f, 322f, 800f, 50f), 36f * s, Alignment.CenterStart, bold = true)
            val (options, selectedIndex) = when (shownPage) {
                "Clock" -> ClockType.entries.map { it.label } to settings.clockType.ordinal
                "Divider" -> DividerType.entries.map { it.label } to settings.dividerType.ordinal
                else -> listOf(settings.solidBackgroundLabel, "Gradient", "Album art") to settings.backgroundType.ordinal
            }
            AppearanceTypeSelector(grid, typeLabel, options, selectedIndex, expandedAppearance == shownPage,
                { expanded -> expandedAppearance = if (expanded) shownPage else null }) { index ->
                onChange(when (shownPage) {
                    "Clock" -> settings.copy(clockType = ClockType.entries[index])
                    "Divider" -> settings.selectDividerType(DividerType.entries[index])
                    else -> settings.selectBackgroundType(BackgroundType.entries[index])
                })
            }
            val customizeEnabled = shownPage != "Divider" || settings.dividerType != DividerType.NONE
            val appearance = shownPage.lowercase()
            AppearanceActionButton(grid, "Customize", R.drawable.settings_customize_button, 596f,
                enabled = customizeEnabled) { page = "Customize $appearance" }
            AppearanceActionButton(grid, "Reset all", R.drawable.settings_reset_all_button, 751f) {
                prompt = "$appearance-reset"
            }
        } else if (shownPage in setOf("Customize background", "Customize clock", "Customize divider")) {
            val backgroundPresets = shownPage == "Customize background" && settings.backgroundType != BackgroundType.ALBUM_ART
            val digitalClock = shownPage == "Customize clock" && settings.clockType == ClockType.DIGITAL
            val presetScroll = if (settings.backgroundType == BackgroundType.GRADIENT) gradientPresetScroll else solidPresetScroll
            Column(grid.place(95f, 264f, 800f, 800f)) {
                heading(when (shownPage) {
                    "Customize background" -> "Background"
                    "Customize divider" -> settings.dividerType.label
                    "Customize clock" -> if (digitalClock) settings.clockType.label else "Analog style"
                    else -> shownPage
                }, inset = 0f)
                gap(if (shownPage == "Customize background") 28f else 18f)
                if (shownPage == "Customize background" && settings.backgroundType == BackgroundType.ALBUM_ART) {
                    toggle("Blur album art", settings.blurAlbumArt, inset = 12f) { onChange(settings.copy(blurAlbumArt = it)) }
                }
                if (digitalClock) {
                    toggle("24-hour clock", settings.twentyFourHour, inset = 12f) { onChange(settings.copy(twentyFourHour = it)) }
                    gap(29f)
                }
                Column(Modifier.fillMaxWidth()
                    .then(if (backgroundPresets) Modifier.weight(1f).verticalScroll(presetScroll) else Modifier)
                    .padding(horizontal = (15f * s).dp).selectableGroup()) {
                    when (shownPage) {
                        "Customize background" -> PlayerBackground.entries.filter {
                            settings.backgroundType != BackgroundType.ALBUM_ART && it != PlayerBackground.ALBUM_ART && (it.gradientAsset != null) == (settings.backgroundType == BackgroundType.GRADIENT)
                        }.forEach {
                            choice(it.label, settings.background == it, it.color, 122f, it.gradientAsset) {
                                onChange(settings.selectBackground(it))
                            }
                            gap(34f)
                        }
                        "Customize clock" -> if (digitalClock) {
                            ClockStyle.entries.forEach { style ->
                                choice(style.label, settings.clock == style, height = 122f) {
                                    onChange(settings.copy(clock = style))
                                }
                                gap(35f)
                            }
                        } else {
                            val analogScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
                            Column(Modifier.fillMaxWidth().verticalScroll(analogScroll)) {
                                AnalogClockStyle.entries.forEach { style ->
                                    choice(style.label, settings.analogClock == style, height = 122f) {
                                        onChange(settings.copy(analogClock = style))
                                    }
                                    gap(35f)
                                }
                            }
                        }
                        else -> (if (settings.dividerType == DividerType.ANIMATED) animatedDividerStyles else staticDividerStyles).forEach {
                            choice(it.label, settings.divider == it, height = 122f) {
                                onChange(if (it in animatedDividerStyles) settings.selectAnimatedDivider(it) else settings.selectStaticDivider(it))
                            }; gap(35f)
                        }
                    }
                }
            }
            if (backgroundPresets) {
                TrackScrollbar(grid, presetScroll, emptyList(), "Background presets",
                    top = 342f, showAlphabetIndicator = false)
            }
        } else if (shownPage == "Manage folders") {
            val folders = if (preview == null) sources.state.folders else {
                demoFolderTree.contents(null).filter { it.id in settings.sources }.map {
                    OnboardingFolder(it.id, if (it.id == "music") "My Music" else it.name, "USB storage - ${it.name}")
                }
            }
            SettingsFolderList(
                grid, folderScroll, folders, canEdit = !sources.busy,
                onAdd = {
                    if (preview == null) sources.add() else prompt = "add"
                },
                onExclusions = {
                    if (preview == null) prompt = "real-exclusions" else page = "Exclusions"
                },
                onRemove = { prompt = it.uri },
                onRescan = { rescan(it.uri) },
                onPermissions = { if (preview == null) sources.grantAccessAgain(it) },
                onReset = { prompt = if (preview == null) "real-reset" else "reset" },
            )
        } else if (shownPage == "Exclusions") {
            Column(grid.place(41f, 264f, 890f, 732f).verticalScroll(rememberScrollState())) {
                heading("Exclusions")
                gap(30f)
                val candidates = demoFolderTree.entries.filter { it.directory && it.parent != null && demoFolderTree.source(it.id)?.id in settings.sources }
                if (candidates.isEmpty()) heading("No subfolders to exclude", false)
                candidates.forEach { folder ->
                    toggle(demoFolderTree.path(folder, null), folder.id in settings.exclusions) { excluded ->
                        onChange(settings.copy(exclusions = if (excluded) settings.exclusions + folder.id else settings.exclusions - folder.id))
                    }
                }
            }
        }
    }
    val resetAppearance = when (prompt) {
        "background-reset" -> "background"
        "clock-reset" -> "clock"
        "divider-reset" -> "divider"
        else -> null
    }
    if (resetAppearance != null) {
        AlertDialog(onDismissRequest = { prompt = null },
            text = { Text("Reset $resetAppearance to default?") },
            confirmButton = { TextButton(onClick = {
                onChange(when (resetAppearance) {
                    "clock" -> settings.resetClock()
                    "divider" -> settings.resetDivider()
                    else -> settings.resetBackground()
                })
                prompt = null
            }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { prompt = null }) { Text("Cancel") } })
    }
    prompt?.takeIf { resetAppearance == null && preview != null }?.takeUnless { it.startsWith("real-") || it.startsWith("content:") }?.let { target ->
        val available = demoFolderTree.contents(null).filter { it.id !in settings.sources }
        AlertDialog(onDismissRequest = { prompt = null }, title = { Text(when (target) { "add" -> "Add demo folder"; "reset" -> "Remove all libraries?"; else -> "Remove folder?" }) },
            text = {
                if (target == "add") Column {
                    Text("Device folder discovery is not connected yet. Choose an existing demo source.")
                    if (available.isEmpty()) Text("All demo folders are already added.")
                    available.forEach { source -> TextButton(onClick = { onChange(settings.copy(sources = settings.sources + source.id)); prompt = null }) { Text(source.name) } }
                } else Text("${if (target == "reset") "All libraries" else demoFolderTree.get(target)?.name ?: "This folder"} will be removed from folder browsing. Files on storage are kept.")
            }, confirmButton = { if (target != "add") TextButton(onClick = {
                onChange(if (target == "reset") settings.copy(sources = emptySet(), exclusions = emptySet())
                    else settings.copy(sources = settings.sources - target, exclusions = settings.exclusions.filterNot { demoFolderTree.source(it)?.id == target }.toSet()))
                prompt = null
            }) { Text("Remove") } }, dismissButton = { TextButton(onClick = { prompt = null }) { Text(if (target == "add") "Close" else "Cancel") } })
    }
}

@Composable
private fun AppearanceActionButton(
    grid: PlayerGrid, label: String, @DrawableRes labelArtwork: Int, y: Float,
    enabled: Boolean = true, onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background = if (pressed) R.drawable.drawer_menu_button_background_pressed
        else R.drawable.drawer_menu_button_background
    Box(grid.place(250f, y, 500f, 95f).clip(RoundedCornerShape((42f * grid.scale).dp))
        .alpha(if (enabled) 1f else 0.4f)
        .clickable(interactionSource = interaction, indication = null,
            enabled = enabled, role = Role.Button, onClick = onClick)) {
        Image(painterResource(background), null, Modifier.matchParentSize(), alpha = NESTED_SETTINGS_BUTTON_BACKGROUND_ALPHA)
        Image(painterResource(labelArtwork), label, Modifier.matchParentSize())
    }
}

@Composable
private fun SettingsSectionHeading(text: String, scale: Float, cyan: Boolean, inset: Float) {
    PlayerLabel(text, Modifier.fillMaxWidth().height((50f * scale).dp).padding(start = (inset * scale).dp),
        36f * scale, Alignment.CenterStart, bold = true, color = if (cyan) Color.Cyan else Color.White)
}

@Composable
internal fun SettingsFolderList(
    grid: PlayerGrid,
    scroll: LazyListState,
    folders: List<OnboardingFolder>,
    canEdit: Boolean,
    onAdd: () -> Unit,
    onExclusions: () -> Unit,
    onRemove: (OnboardingFolder) -> Unit,
    onRescan: (OnboardingFolder) -> Unit,
    onPermissions: (OnboardingFolder) -> Unit,
    onReset: () -> Unit,
) {
    val scale = grid.scale
    val cardGap = (24f * scale).dp
    val cardGapPx = with(LocalDensity.current) { cardGap.roundToPx() }
    val visibleCards by remember(scroll, cardGapPx) {
        derivedStateOf(structuralEqualityPolicy()) {
            val layout = scroll.layoutInfo
            // A retained item can still be composed, and its trailing gap alone can be visible.
            layout.visibleItemsInfo.filter { item ->
                item.offset < layout.viewportEndOffset &&
                    item.offset + item.size - cardGapPx > layout.viewportStartOffset
            }.mapTo(mutableSetOf()) { it.key }
        }
    }
    LazyColumn(grid.place(50f, 277f, 900f, 747f), state = scroll) {
        item {
            Column {
                SettingsAction("Add folder", scale, icon = R.drawable.settings_add_folder_icon, enabled = canEdit, onClick = onAdd)
                Spacer(Modifier.height((22f * scale).dp))
                SettingsAction("Exclusions", scale, icon = R.drawable.settings_exclusions_icon, enabled = canEdit, onClick = onExclusions)
                Spacer(Modifier.height((82f * scale).dp))
                SettingsSectionHeading("Added folders", scale, cyan = false, inset = 47f)
                Spacer(Modifier.height((39f * scale).dp))
                if (folders.isEmpty()) {
                    SettingsSectionHeading("No folders added", scale, cyan = false, inset = 47f)
                    Spacer(Modifier.height(cardGap))
                }
            }
        }
        items(folders, key = { it.uri }) { source ->
            SettingsFolderCard(source.name, source.location, scale, canEdit,
                marquee = source.uri in visibleCards,
                onRemove = { onRemove(source) }, onRescan = { onRescan(source) },
                onPermissions = { onPermissions(source) })
            Spacer(Modifier.height(cardGap))
        }
        item {
            SettingsAction("Reset all (remove all libraries)", scale,
                icon = R.drawable.settings_reset_library_icon, enabled = canEdit,
                edgeHighlights = false, onClick = onReset)
        }
    }
}
