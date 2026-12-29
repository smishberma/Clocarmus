package com.example.clocarmus.ui.player

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.example.clocarmus.ui.theme.InterFontFamily
import org.json.JSONArray
import kotlinx.coroutines.channels.Channel
import com.example.clocarmus.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator

internal data class DrawerApp(val component: ComponentName, val label: String, val icon: ImageBitmap)

internal class DrawerCatalogSnapshot(val apps: List<DrawerApp>) {
    val appsById: Map<String, DrawerApp> = apps.associateBy { it.component.flattenToString() }
}

internal const val DRAWER_COLUMN_WIDTH = 214f
private const val DRAWER_ROW_PITCH = 243f
internal const val DRAWER_ICON_SIZE = 124f
internal const val APP_UNAVAILABLE = "App unavailable"

@Suppress("DEPRECATION")
private fun loadDrawerApps(context: Context): List<DrawerApp> {
    val pm = context.packageManager
    val collator = Collator.getInstance()
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .filter { it.activityInfo.packageName != context.packageName && it.activityInfo.enabled && it.activityInfo.exported }
        .distinctBy { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        .mapNotNull { entry ->
            try {
                val drawable = entry.loadIcon(pm)
                val bitmap = Bitmap.createBitmap(168, 168, Bitmap.Config.ARGB_8888)
                drawable.setBounds(0, 0, 168, 168)
                drawable.draw(Canvas(bitmap))
                DrawerApp(ComponentName(entry.activityInfo.packageName, entry.activityInfo.name), entry.loadLabel(pm).toString(), bitmap.asImageBitmap())
            } catch (_: RuntimeException) { null } // Package may disappear while discovery runs.
        }.sortedWith { a, b ->
            val label = collator.compare(a.label, b.label)
            if (label != 0) label else a.component.flattenToString().compareTo(b.component.flattenToString())
        }
}

/** Discovery is serialized; requests arriving during a scan are conflated. */
internal class DrawerCatalog {
    var snapshot by mutableStateOf<DrawerCatalogSnapshot?>(null)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var pins by mutableStateOf<List<String>>(emptyList())
        private set
    var pinsLoaded by mutableStateOf(false)
        private set
    val refreshes = Channel<Unit>(Channel.CONFLATED)
    val pinWrites = Channel<List<String>>(Channel.CONFLATED)
    private val removedPackagesDuringLoad = mutableSetOf<String>()

    fun refresh() { if (!refreshing) refreshes.trySend(Unit) }

    suspend fun refreshFrom(discoverApps: () -> List<DrawerApp>) {
        refreshing = true
        try {
            snapshot = withContext(Dispatchers.IO) { DrawerCatalogSnapshot(discoverApps()) }
        } finally {
            refreshing = false
        }
    }

    fun togglePin(identity: String) = updatePins(toggleDrawerPin(pins, identity))
    fun unpin(identity: String) = updatePins(pins - identity)
    fun savePinOrder(draft: List<String>) = updatePins(reconcileDrawerPinOrder(draft, pins))

    fun loadPins(saved: List<String>) {
        pins = saved
        pinsLoaded = true
        if (removedPackagesDuringLoad.isNotEmpty()) {
            updatePins(saved.filterNot { ComponentName.unflattenFromString(it)?.packageName in removedPackagesDuringLoad })
            removedPackagesDuringLoad.clear()
        }
    }

    fun onPackageBroadcast(intent: Intent) {
        if (intent.action == Intent.ACTION_PACKAGE_FULLY_REMOVED) {
            intent.data?.schemeSpecificPart?.let(::removePackagePins)
        } else {
            refreshes.trySend(Unit)
        }
    }

    private fun removePackagePins(packageName: String) {
        if (pinsLoaded) updatePins(pins.filterNot { ComponentName.unflattenFromString(it)?.packageName == packageName })
        else removedPackagesDuringLoad.add(packageName)
    }

    private fun updatePins(updated: List<String>) {
        if (!pinsLoaded || updated == pins) return
        pins = updated
        pinWrites.trySend(pins)
    }
}

@Composable
internal fun rememberDrawerApps(): DrawerCatalog {
    val context = LocalContext.current
    val catalog = remember { DrawerCatalog() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(catalog) {
        val preferences = withContext(Dispatchers.IO) { context.getSharedPreferences("drawer_pins", Context.MODE_PRIVATE) }
        val savedPins = withContext(Dispatchers.IO) {
            try {
                val array = JSONArray(preferences.getString("components_v1", "[]"))
                (0 until array.length()).map { array.getString(it) }
                    .filter { ComponentName.unflattenFromString(it) != null }.distinct()
            } catch (_: Exception) { emptyList() }
        }
        catalog.loadPins(savedPins)
        for (pins in catalog.pinWrites) withContext(Dispatchers.IO) {
            preferences.edit().putString("components_v1", JSONArray(pins).toString()).commit()
        }
    }
    DisposableEffect(context, lifecycle) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                catalog.onPackageBroadcast(intent)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED); addDataScheme("package")
        }
        context.registerReceiver(receiver, filter)
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE)
            addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE)
        })
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) catalog.refreshes.trySend(Unit)
        }
        lifecycle.addObserver(observer)
        onDispose { context.unregisterReceiver(receiver); lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(catalog) {
        catalog.refreshes.trySend(Unit)
        for (request in catalog.refreshes) {
            try { catalog.refreshFrom { loadDrawerApps(context) } }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: RuntimeException) {
                Toast.makeText(context, "Unable to refresh apps. Please try again.", Toast.LENGTH_SHORT).show()
            }
        }
    }
    return catalog
}

private data class DrawerOptions(val identity: String, val fromDock: Boolean = false)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun AppDrawer(
    catalog: DrawerCatalog?,
    menuOpen: Boolean,
    onMenuChanged: (Boolean) -> Unit,
    onPopupChanged: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var search by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var options by remember { mutableStateOf<DrawerOptions?>(null) }
    var pinDraft by remember { mutableStateOf<List<String>?>(null) }
    val editing = pinDraft != null
    val snapshot = catalog?.snapshot
    val apps = snapshot?.apps
    val pins = catalog?.pins.orEmpty()
    val dockOrder = remember(pinDraft, pins) { pinDraft?.let { reconcileDrawerPinOrder(it, pins) } ?: pins }
    val pinned = remember(dockOrder, snapshot) { resolveDrawerPins(dockOrder, snapshot?.appsById.orEmpty()) }
    val pages = drawerPageCount(apps.orEmpty().size, DRAWER_APPS_PER_PAGE)
    val dockPages = drawerPageCount(pinned.size, DRAWER_PINS_PER_PAGE)
    val pager = rememberPagerState { pages }
    val dockPager = rememberPagerState { dockPages }
    val scope = rememberCoroutineScope()
    val searchScroll = rememberLazyListState()
    val popup = search || options != null
    val suspendTimeout = popup || editing
    DisposableEffect(Unit) { onDispose { onPopupChanged(false) } }
    SideEffect { onPopupChanged(suspendTimeout) }
    fun closeSearch() { keyboard?.hide(); query = ""; search = false }
    fun dismissMenu() = onMenuChanged(false)
    fun closePinEditor() {
        pinDraft = null
        dockPager.requestScrollToPage(dockPager.currentPage)
    }
    BackHandler {
        when {
            editing -> closePinEditor()
            options != null -> options = null
            search -> closeSearch()
            menuOpen -> dismissMenu()
            else -> onClose()
        }
    }
    ClampDrawerPager(pager, pages)
    ClampDrawerPager(dockPager, dockPages)
    fun launch(intent: Intent) {
        try { context.startActivity(intent); keyboard?.hide(); onClose() }
        catch (_: RuntimeException) { Toast.makeText(context, "Unable to open this app. It may be unavailable or disabled.", Toast.LENGTH_SHORT).show() }
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().observeCompletedTaps(menuOpen, onlyUnconsumed = true) { dismissMenu() },
    ) {
        val grid = PlayerGrid(maxWidth.value, maxHeight.value)
        val keyboardHeight = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp().value }
        val availableHeight = 1236f - keyboardHeight / grid.scale
        if (!popup) {
            if (editing) {
                Box(
                    grid.place(113f, 43f, 657f, 84f)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(Color.White)
                        .clickable(interactionSource = null, indication = null, role = Role.Button) {
                            catalog?.savePinOrder(dockOrder)
                            closePinEditor()
                        },
                ) {
                    PlayerLabel("Done", Modifier.fillMaxSize(), 34f * grid.scale, bold = true, color = Color.Black)
                }
            } else {
                DrawerAsset(
                    R.drawable.drawer_search_bar, "Search apps", grid.place(113f, 43f, 657f, 84f),
                    background = R.drawable.player_search_bar_redesign01
                ) {
                    dismissMenu()
                    search = true
                }
                DrawerAsset(
                    if (menuOpen) R.drawable.drawer_app_drawer_menu_active else R.drawable.drawer_app_drawer_menu,
                    "App drawer menu",
                    grid.place(779f, 38f, 93f, 93f).semantics { selected = menuOpen },
                    Modifier.size(((if (menuOpen) 71f else 44f) * grid.scale).dp),
                ) { onMenuChanged(!menuOpen) }
            }
            if (menuOpen && !editing) {
                DrawerAsset(
                    R.drawable.drawer_system_settings_button, "System settings", grid.place(250f, 189f, 500f, 95f),
                    background = R.drawable.drawer_menu_button_background,
                    pressedBackground = R.drawable.drawer_menu_button_background_pressed
                ) {
                    launch(Intent(Settings.ACTION_SETTINGS))
                }
                DrawerAsset(
                    R.drawable.drawer_refresh_apps_button, "Refresh apps", grid.place(250f, 343f, 500f, 95f),
                    background = R.drawable.drawer_menu_button_background,
                    pressedBackground = R.drawable.drawer_menu_button_background_pressed
                ) {
                    catalog?.refresh()
                    dismissMenu()
                }
            } else {
                VerticalPager(pager, grid.place(72f, 162f, 856f, 665f)) { page ->
                    Box(Modifier.fillMaxSize()) {
                        val entries = apps.orEmpty()
                        val range = drawerPageRange(page, entries.size, DRAWER_APPS_PER_PAGE)
                        entries.slice(range).forEachIndexed { index, app ->
                            DrawerTile(
                                grid, app,
                                x = index % DRAWER_COLUMNS * DRAWER_COLUMN_WIDTH,
                                y = index / DRAWER_COLUMNS * DRAWER_ROW_PITCH,
                                showLabel = true,
                                onClick = if (editing) null else ({ launch(Intent.makeMainActivity(app.component)) }),
                                onLongClick = { options = DrawerOptions(app.component.flattenToString()) },
                            )
                        }
                    }
                }
                if (apps.isNullOrEmpty()) PlayerLabel(
                    if (apps == null) "Loading apps…" else "No launchable apps",
                    grid.place(70f, 450f, 860f, 80f), 34f * grid.scale,
                )
                if (catalog?.refreshing == true && apps != null) {
                    PlayerLabel("Refreshing…", grid.place(690f, 129f, 230f, 30f), 22f * grid.scale)
                }
                if (pages > 1) Column(
                    grid.place(910f, 162f, 61f, 657f),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    repeat(pages) { page ->
                        DrawerPageDot(
                            Modifier.weight(1f, fill = false).heightIn(max = (44f * grid.scale).dp).fillMaxSize(),
                            "App page ${page + 1} of $pages", pager.currentPage == page, 22f * grid.scale, 17f * grid.scale,
                        ) { scope.launch { pager.animateScrollToPage(page) } }
                    }
                }
            }
            DrawerDock(
                grid, pinned, catalog?.pinsLoaded == true, dockPager, dockPages,
                editing = editing,
                onMove = { order -> if (pinDraft != null) pinDraft = order },
                onPage = { page ->
                    dismissMenu()
                    scope.launch { dockPager.animateScrollToPage(page) }
                },
                onActivate = { pin ->
                    dismissMenu()
                    val app = pin.app
                    if (app == null) Toast.makeText(context, APP_UNAVAILABLE, Toast.LENGTH_SHORT).show()
                    else launch(Intent.makeMainActivity(app.component))
                },
                onOptions = { pin ->
                    dismissMenu()
                    options = DrawerOptions(pin.identity, fromDock = true)
                },
            )
            DrawerButton(grid, true, 1f) { if (editing) closePinEditor() else onClose() }
        } else if (options == null) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }
            val top = if (keyboardHeight > 0f) 150f else 240f
            val bottom = minOf(1100f, availableHeight - 40f).coerceAtLeast(top + 250f)
            GradientPanelBackground(grid.place(70f, top, 860f, bottom - top))
            BasicTextField(query, { query = it }, grid.place(110f, top + 30f, 780f, 90f).background(Color.White, RoundedCornerShape((24f * grid.scale).dp))
                .padding((16f * grid.scale).dp).focusRequester(focus).semantics { contentDescription = "App name" },
                singleLine = true, textStyle = TextStyle(color = Color.Black, fontFamily = InterFontFamily,
                    fontSize = (34f * grid.scale).sp, textAlign = TextAlign.Left),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.Black), decorationBox = { field ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (query.isEmpty()) PlayerLabel("Search apps", Modifier.fillMaxWidth(), 34f * grid.scale,
                            alignment = Alignment.CenterStart, color = Color.Black)
                        Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { field() }
                    }
                })
            val results = apps.orEmpty().filter { drawerNameMatches(it.label, query) }.distinctBy { it.component }
            LazyColumn(grid.place(110f, top + 150f, 780f, bottom - top - 190f), state = searchScroll) {
                if (results.isEmpty()) item { PlayerLabel("No apps found", Modifier.fillMaxWidth().height((100f * grid.scale).dp), 34f * grid.scale) }
                items(results, key = { it.component.flattenToString() }) { app ->
                    Row(Modifier.fillMaxWidth().height((110f * grid.scale).dp).combinedClickable(role = Role.Button,
                        onClick = { launch(Intent.makeMainActivity(app.component)) },
                        onLongClick = { keyboard?.hide(); options = DrawerOptions(app.component.flattenToString()) }),
                        verticalAlignment = Alignment.CenterVertically) {
                        Image(app.icon, null, Modifier.size((80f * grid.scale).dp))
                        Spacer(Modifier.width((30f * grid.scale).dp))
                        PlayerLabel(app.label, Modifier.weight(1f).height((80f * grid.scale).dp), 34f * grid.scale, alignment = Alignment.CenterStart, marquee = true)
                    }
                }
            }
            DrawerSearchAction(grid, "Clear", 90f, top - 110f) { query = "" }
            DrawerSearchAction(grid, "Close", 530f, top - 110f, onClick = ::closeSearch)
        } else {
            val selectedApp = checkNotNull(options)
            val identity = selectedApp.identity
            val app = snapshot?.appsById?.get(identity)
            val isPinned = identity in pins
            val canReorder = selectedApp.fromDock && isPinned
            val pinButtonY = when {
                canReorder -> 435f
                app == null -> 529f
                else -> 455f
            }
            GradientPanelBackground(
                grid.place(120f, 400f, 760f, 338f).clip(RoundedCornerShape((56f * grid.scale).dp)),
                contentScale = ContentScale.Crop
            )
            DrawerAppIcon(app, null, grid.place(189f, 455f, 168f, 168f))
            PlayerLabel(app?.label ?: APP_UNAVAILABLE, grid.place(140f, 645f, 266f, 50f),
                (if (app == null) 30f else 34f) * grid.scale, marquee = true)
            if (isPinned || app != null) {
                DrawerPill(grid, if (isPinned) "Unpin" else "Pin", 408f, pinButtonY, 404f,
                    enabled = catalog?.pinsLoaded == true, icon = R.drawable.drawer_pin) {
                    if (isPinned) catalog?.unpin(identity) else catalog?.togglePin(identity)
                    options = null
                    closeSearch()
                    scope.launch { pager.scrollToPage(0) }
                }
            }
            if (canReorder) {
                DrawerPill(grid, "Drag and drop", 408f, 525f, 404f, icon = R.drawable.queue_handle) {
                    dockPager.requestScrollToPage(dockPager.currentPage)
                    pinDraft = pins
                    options = null
                    dismissMenu()
                }
            }
            if (app != null) {
                DrawerPill(grid, "App info", 408f, if (canReorder) 615f else 545f, 404f, icon = R.drawable.options_info_icon) {
                    launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.component.packageName}")))
                }
            }
            CollectionsButton("Close", grid, 293f, y = 810f) { options = null }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ClampDrawerPager(pager: PagerState, pages: Int) {
    LaunchedEffect(pager, pages) {
        if (pager.currentPage >= pages) pager.scrollToPage(pages - 1)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DrawerDock(
    grid: PlayerGrid,
    pins: List<DrawerPin<DrawerApp>>,
    pinsLoaded: Boolean,
    pager: PagerState,
    pages: Int,
    editing: Boolean,
    onMove: (List<String>) -> Unit,
    onPage: (Int) -> Unit,
    onActivate: (DrawerPin<DrawerApp>) -> Unit,
    onOptions: (DrawerPin<DrawerApp>) -> Unit,
) {
    Box(grid.place(60f, 857f, DRAWER_DOCK_WIDTH, 237f)
        .clip(RoundedCornerShape((66f * grid.scale).dp))) {
        Image(painterResource(R.drawable.drawer_dock_panel), null, Modifier.matchParentSize(),
            contentScale = ContentScale.FillBounds)
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !editing && pages > 1) { page ->
            if (pins.isEmpty() && pinsLoaded) {
                PlayerLabel("No pinned apps", Modifier.fillMaxSize(), 36f * grid.scale)
            }
            if (!editing) Box(Modifier.fillMaxSize()) {
                pins.slice(drawerPageRange(page, pins.size, DRAWER_PINS_PER_PAGE)).forEachIndexed { index, pin ->
                    key(pin.identity) {
                        DrawerTile(
                            grid, pin.app, x = DRAWER_DOCK_START + index * DRAWER_COLUMN_WIDTH, y = 41f, showLabel = false,
                            onClick = { onActivate(pin) }, onLongClick = { onOptions(pin) },
                        )
                    }
                }
            }
        }
        if (editing) ReorderableDrawerPins(grid, pins, pager, pages, onMove, onPage)
        else DrawerDockDots(grid, pager.currentPage, pages, onPage)
    }
}

@Composable
internal fun BoxScope.DrawerDockDots(
    grid: PlayerGrid, currentPage: Int, pages: Int, onPage: (Int) -> Unit, enabled: Boolean = true,
) {
    if (pages <= 1) return
    Row(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((44f * grid.scale).dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        repeat(pages) { page ->
            DrawerPageDot(
                Modifier.weight(1f, fill = false).widthIn(max = (36f * grid.scale).dp).fillMaxSize(),
                "Dock page ${page + 1} of $pages", currentPage == page, 18f * grid.scale, 14f * grid.scale, enabled,
            ) { onPage(page) }
        }
    }
}

@Composable
private fun DrawerPageDot(
    modifier: Modifier, label: String, active: Boolean, activeSize: Float, inactiveSize: Float,
    enabled: Boolean = true, onClick: () -> Unit,
) {
    Box(
        modifier.semantics { contentDescription = label; selected = active }
            .clickable(role = Role.Tab, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val dotSize = (if (active) activeSize else inactiveSize).dp
        Box(Modifier.size(dotSize).clip(CircleShape).background(if (active) Color.White else Color.Gray))
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DrawerTile(
    grid: PlayerGrid, app: DrawerApp?, x: Float, y: Float, showLabel: Boolean, onClick: (() -> Unit)?, onLongClick: () -> Unit,
) {
    val label = app?.label ?: APP_UNAVAILABLE
    val interaction = if (onClick == null) Modifier else Modifier.combinedClickable(
        role = Role.Button, onClickLabel = if (app == null) APP_UNAVAILABLE else "Open $label",
        onLongClickLabel = if (app == null) "Unpin options" else "Options for $label",
        onClick = onClick, onLongClick = onLongClick,
    )
    Column(
        Modifier.offset((x * grid.scale).dp, (y * grid.scale).dp)
            .size((DRAWER_COLUMN_WIDTH * grid.scale).dp, ((if (showLabel) 177f else 156f) * grid.scale).dp)
            .then(interaction),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (showLabel) Arrangement.Top else Arrangement.Center,
    ) {
        DrawerAppIcon(app, if (showLabel) null else label, Modifier.size((DRAWER_ICON_SIZE * grid.scale).dp))
        if (showLabel) {
            Spacer(Modifier.height((14f * grid.scale).dp))
            PlayerLabel(label, Modifier.fillMaxWidth().height((34f * grid.scale).dp), 25f * grid.scale)
        }
    }
}

@Composable
internal fun DrawerAppIcon(app: DrawerApp?, label: String?, modifier: Modifier) {
    if (app == null) Image(painterResource(R.drawable.drawer_app_unavailable), label, modifier)
    else Image(app.icon, label, modifier)
}

@Composable
private fun DrawerAsset(
    icon: Int, label: String, modifier: Modifier, artwork: Modifier = Modifier.fillMaxSize(),
    background: Int? = null, pressedBackground: Int? = null, action: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val activeBackground = if (pressed) pressedBackground ?: background else background
    Box(modifier.semantics { contentDescription = label }
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center) {
        Box(artwork.alpha(if (pressed && pressedBackground == null) .75f else 1f)) {
            if (activeBackground != null) {
                Image(painterResource(activeBackground), null, Modifier.matchParentSize())
            }
            Image(painterResource(icon), null, Modifier.fillMaxSize())
        }
    }
}

// Observe completed taps after child controls receive them, without claiming the gesture from either pane.
internal fun Modifier.observeCompletedTaps(
    enabled: Boolean,
    onlyUnconsumed: Boolean = false,
    onTap: (Offset) -> Unit,
): Modifier =
    if (!enabled) this else pointerInput(onlyUnconsumed) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            do {
                val changes = awaitPointerEvent(PointerEventPass.Final).changes
                val change = changes.singleOrNull() ?: break
                if (change.id != down.id || (change.position - down.position).getDistance() > viewConfiguration.touchSlop ||
                    change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) break
                if (!change.pressed && (!onlyUnconsumed || !change.isConsumed)) onTap(change.position)
            } while (change.pressed)
        }
    }

@Composable
private fun DrawerSearchAction(grid: PlayerGrid, label: String, x: Float, y: Float, onClick: () -> Unit) {
    PanelButton(label, grid.place(x, y, 380f, 79f), 34f * grid.scale,
        R.drawable.drawer_search_action_background, R.drawable.drawer_search_action_background_pressed, onClick)
}

@Composable
private fun DrawerPill(
    grid: PlayerGrid, label: String, x: Float, y: Float, width: Float,
    enabled: Boolean = true, icon: Int, action: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(grid.place(x, y, width, 79f).clip(RoundedCornerShape(percent = 50))
        .background(if (pressed) Color.White else Color.Transparent)
        .alpha(if (enabled) 1f else .5f)
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = action)) {
        if (!pressed) OptionButtonArtwork(Modifier.matchParentSize())
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width((30f * grid.scale).dp))
            Image(painterResource(icon), null, Modifier.size((30f * grid.scale).dp),
                colorFilter = ColorFilter.tint(if (pressed) Color.Black else Color.White))
            Spacer(Modifier.width((18f * grid.scale).dp))
            PlayerLabel(label, Modifier.height((60f * grid.scale).dp), 34f * grid.scale, bold = true,
                color = if (pressed) Color.Black else Color.White)
        }
    }
}

@Composable
internal fun DrawerButton(grid: PlayerGrid, open: Boolean, opacity: Float, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(grid.touchTarget(500f, 1158f, 86f).then(Modifier.semantics { contentDescription = if (open) "Close app drawer" else "App drawer" })
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        val drawable = when {
            open -> R.drawable.player_back_button_new
            pressed -> R.drawable.drawer_app_drawer_button_pressed
            else -> R.drawable.drawer_app_drawer_button
        }
        Image(painterResource(drawable), null,
            Modifier.size(((if (open) 54f else 45f) * grid.scale).dp).alpha(opacity),
            colorFilter = if (open && pressed) ColorFilter.tint(PlaybackControlPressedColor) else null)
    }
}
