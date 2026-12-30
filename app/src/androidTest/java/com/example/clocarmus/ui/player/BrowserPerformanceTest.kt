package com.example.clocarmus.ui.player

import android.content.Intent
import android.graphics.Color.red
import android.graphics.Rect
import android.os.SystemClock
import android.os.Looper
import android.test.InstrumentationTestCase
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import com.example.clocarmus.MainActivity
import com.example.clocarmus.library.LibraryPath
import com.example.clocarmus.library.IndexedPlaylist
import com.example.clocarmus.library.LibraryRecord
import com.example.clocarmus.library.PortablePlaylistEdit
import com.example.clocarmus.playback.PodcastHistory
import com.example.clocarmus.ui.startup.OnboardingFolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** A large, generated fixture exercises the real shared browser without library or preference writes. */
@Suppress("DEPRECATION")
class BrowserPerformanceTest : InstrumentationTestCase() {
    fun testPodcastBrowserReopensAtTheCurrentEpisode() {
        val activity = startPlayer()
        val records = List(30) { index ->
            val title = "Episode $index"
            LibraryRecord(title, title, "", "$title.mp3", 0L, 30L - index, "",
                TrackMenuEntry(title, "Station", ""), 0L, emptyList())
        }.reversed()
        val current = mutableStateOf("Episode 14")
        val history = PodcastHistory(instrumentation.targetContext)
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val grid = PlayerGrid(maxWidth.value, maxHeight.value)
                        val open = remember { mutableStateOf(false) }
                        val browserState = rememberSaveableStateHolder()
                        PlayerPaneCrossfade(open.value) { displayed ->
                            if (displayed) {
                                browserState.SaveableStateProvider("podcast-browser") {
                                    PodcastBrowser(grid, records, history, current.value, { 0f },
                                        playing = false, active = open.value, message = "Empty",
                                        onClose = { open.value = false }, onSelect = { _, _ -> },
                                        onMark = { _, _ -> })
                                }
                            } else {
                                TextButton(onClick = { open.value = true }) { Text("Podcast Browser") }
                            }
                        }
                    }
                }
            }
            click("Podcast Browser")
            awaitNode("Episode 14")
            assertNull(find("Episode 0"))

            click("Finished")
            awaitNode("Empty")
            click("Close")
            instrumentation.runOnMainSync { current.value = "Episode 24" }
            click("Podcast Browser")
            awaitNode("Episode 24")
            assertNull(find("Episode 14"))

            SystemClock.sleep(PLAYER_PANE_FADE_DURATION_MS.toLong())
            tapRail(false, "podcast episodes scrollbar")
            awaitNode("Episode 0")
            instrumentation.runOnMainSync { current.value = "Episode 18" }
            instrumentation.waitForIdleSync()
            assertNotNull(find("Episode 0"))
            assertNull(find("Episode 18"))

            click("Close")
            instrumentation.runOnMainSync { current.value = "Unavailable episode" }
            click("Podcast Browser")
            awaitNode("Episode 0")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testCollectionRowsReuseMembershipAndReflectToggles() {
        val activity = startPlayer()
        val target = "test-track"
        val membershipChecks = AtomicInteger()
        val countedTracks = object : AbstractList<String>() {
            override val size = 1
            override fun get(index: Int): String {
                check(Looper.myLooper() != Looper.getMainLooper())
                membershipChecks.incrementAndGet()
                return target
            }
        }
        val library = mutableStateOf(PlaylistLibrary(custom = listOf(
            SavedPlaylist("z", "Zebra", countedTracks), SavedPlaylist("a", "Alpha")
        )))
        val folders = listOf(OnboardingFolder("source", "Music", "Internal storage - Music"))
        val path = "Music/Mixes/Alpha.m3u8"
        val file = IndexedPlaylist("source", "uri", "location", "Alpha.m3u8",
            LibraryPath("source", listOf("dir"), listOf("Mixes")),
            "initial", listOf(null))
        val portable = mutableStateOf(file)
        val submitted = java.util.concurrent.atomic.AtomicReference<PortablePlaylistEdit>()
        fun checkbox(label: String): AccessibilityNodeInfo {
            var node = awaitNode(label)
            while (!node.isCheckable && node.parent != null) node = node.parent
            assertTrue(node.isCheckable)
            return node
        }
        fun awaitChecked(label: String, expected: Boolean = true) {
            val deadline = SystemClock.uptimeMillis() + 5_000L
            while (SystemClock.uptimeMillis() < deadline) {
                val node = checkbox(label)
                if (node.refresh() && node.isChecked == expected) return
                SystemClock.sleep(50)
            }
            fail("$label did not reach checked=$expected")
        }
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val files = remember(portable.value) { listOf(portable.value) }
                        val inputs = MembershipInputs(library.value, files)
                        val membership = rememberPlaylistMembership(inputs)
                        TrackCollectionsPopup(PlayerGrid(maxWidth.value, maxHeight.value), membership, target,
                            { id -> library.value = library.value.toggleMembership(id, target, 1L) }, {}, {},
                            current = membership?.inputs == inputs,
                            portableActions = PortablePlaylistActions(folders, false) { submitted.set(it) })
                    }
                }
            }
            val alpha = checkbox("Alpha")
            val zebra = checkbox("Zebra")
            assertFalse(alpha.isChecked)
            assertTrue(zebra.isChecked)
            assertTrue(Rect().also(alpha::getBoundsInScreen).top < Rect().also(zebra::getBoundsInScreen).top)
            assertEquals(1, membershipChecks.get())

            instrumentation.runOnMainSync {
                library.value = library.value.copy(played = listOf(TimedTrack(target, 1L)))
            }
            instrumentation.waitForIdleSync()
            assertEquals(1, membershipChecks.get())

            click("Alpha")
            awaitChecked("Alpha")
            assertTrue(checkbox("Zebra").isChecked)
            assertEquals(1, membershipChecks.get())
            click("Favorites")
            awaitChecked("Favorites")

            assertFalse(checkbox(path).isChecked)
            click(path)
            assertEquals(PortablePlaylistEdit.Add(file, target), submitted.get())
            assertFalse(checkbox(path).isChecked)
            val saved = file.copy(revision = "saved", trackIds = listOf(null, target))
            instrumentation.runOnMainSync { portable.value = saved }
            awaitChecked(path)
            assertNull(find("Add"))
            click(path)
            assertEquals(PortablePlaylistEdit.Remove(saved, 1), submitted.get())
            instrumentation.runOnMainSync { portable.value = file }
            awaitChecked(path, expected = false)
            assertTrue(checkbox("Alpha").isChecked)

            val repeated = saved.copy(revision = "repeated",
                trackIds = saved.trackIds + target)
            instrumentation.runOnMainSync { portable.value = repeated }
            awaitChecked(path)
            click(path)
            assertEquals(PortablePlaylistEdit.Remove(repeated, 2), submitted.get())
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testLargePlaylistListsBuildNearbyCaptionsAndJumpToBothEnds() {
        val activity = startPlayer()
        val captions = AtomicInteger()
        val names = object : AbstractList<String>() {
            override val size = 1
            override fun get(index: Int): String {
                captions.incrementAndGet()
                return "Mixes"
            }
        }
        val path = LibraryPath("source", listOf("dir"), names)
        val files = List(5_000) { i ->
            val name = "File " + i.toString().padStart(4, '0')
            IndexedPlaylist("source", "uri$i", "location$i", "$name.m3u8", path,
                "initial", listOf("song", null, "song"))
        }
        val library = PlaylistLibrary(custom = listOf(SavedPlaylist("a", "Alpha")))
        val inputs = MembershipInputs(library, files)
        val popup = mutableStateOf(false)
        val submitted = java.util.concurrent.atomic.AtomicReference<PortablePlaylistEdit>()
        val actions = PortablePlaylistActions(emptyList(), false) { submitted.set(it) }
        var opened: String? = null
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val grid = PlayerGrid(maxWidth.value, maxHeight.value)
                        val inactivity = rememberBrowsingReturnInactivity(true, suspended = false) {}
                        val membership = rememberPlaylistMembership(inputs)
                        if (popup.value) {
                            TrackCollectionsPopup(grid, membership, "song", {}, {}, {},
                                current = membership?.inputs == inputs, portableActions = actions)
                        } else {
                            PlaylistsPane(grid, null, library, emptyMap(), null, false, inactivity, {},
                                { _, _, _ -> }, {}, { opened = it }, { _, _, _ -> }, {}, files, actions)
                        }
                    }
                }
            }
            awaitNode("Alpha")
            assertNull(find("File 4999"))
            tapRail(true, "playlists scrollbar")
            click("File 4999")
            await { opened == files.last().id }
            tapRail(false, "playlists scrollbar")
            awaitNode("Favorites")
            assertTrue("Overview read ${captions.get()} captions", captions.get() in 1..200)

            captions.set(0)
            instrumentation.runOnMainSync { popup.value = true }
            awaitNode("Manage playlists scrollbar")
            assertNull(find("Mixes/File 4999.m3u8"))
            tapRail(true, "Manage playlists scrollbar")
            click("Mixes/File 4999.m3u8")
            assertEquals(PortablePlaylistEdit.Remove(files.last(), 2), submitted.get())
            tapRail(false, "Manage playlists scrollbar")
            awaitNode("Favorites")
            assertTrue("Popup read ${captions.get()} captions", captions.get() in 1..200)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testSupersededBrowserSearchCannotReplaceNewerResults() {
        val activity = startPlayer()
        val query = mutableStateOf("old")
        val oldStarted = CountDownLatch(1)
        val releaseOld = CountDownLatch(1)
        val oldFinished = CountDownLatch(1)
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    val requested = query.value
                    val results = rememberBrowserResults(query = requested) {
                        val onMainThread = Looper.myLooper() == Looper.getMainLooper()
                        if (requested == "old") {
                            oldStarted.countDown()
                            releaseOld.await(5, TimeUnit.SECONDS)
                            oldFinished.countDown()
                        }
                        if (onMainThread) "Search ran on main" else "Results for $requested"
                    }
                    results?.let { androidx.compose.material3.Text(it.content) }
                }
            }
            assertTrue(oldStarted.await(5, TimeUnit.SECONDS))
            instrumentation.runOnMainSync { query.value = "new" }
            awaitNode("Results for new")
            releaseOld.countDown()
            assertTrue(oldFinished.await(5, TimeUnit.SECONDS))
            instrumentation.waitForIdleSync()
            awaitNode("Results for new")
            assertNull(find("Results for old"))
        } finally {
            releaseOld.countDown()
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testLargeBrowserOnlyBuildsNearbyRowsAndScrollbarRetainsActions() {
        val activity = startPlayer()
        awaitNode("Menu")
        val reads = AtomicInteger()
        val tracks = object : AbstractList<TrackMenuEntry>() {
            override val size = 10_000
            override fun get(index: Int): TrackMenuEntry {
                reads.incrementAndGet()
                return TrackMenuEntry("Track ${index.toString().padStart(5, '0')}", "Artist", "Album", id = "track:$index")
            }
        }
        val scroll = LazyListState()
        val selected = mutableStateOf<String?>(null)
        var options: String? = null
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    CompositionLocalProvider(LocalTrackOptions provides TrackOptionsEntry({ options = it }, false)) {
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            TrackMenuPane(PlayerGrid(maxWidth.value, maxHeight.value), tracks, selected.value, false,
                                scroll, "", {}, {}, {}, {}, { selected.value = it }, onShuffleAll = {})
                        }
                    }
                }
            }
            await { scroll.layoutInfo.visibleItemsInfo.isNotEmpty() }
            awaitNode("Shuffle all")
            assertTrue("Opening 10,000 tracks must not build every row: ${reads.get()}", reads.get() < 300)
            val rail = Rect().also { awaitNode("tracks scrollbar").getBoundsInScreen(it) }
            tapRail(bottom = true)
            await { !scroll.canScrollForward && scroll.layoutInfo.visibleItemsInfo.any { it.index == 10_000 } }
            assertEquals(rail, Rect().also { awaitNode("tracks scrollbar").getBoundsInScreen(it) })
            assertNull(find("Shuffle all"))
            assertTrue("Jumping to the end must not build intermediate rows: ${reads.get()}", reads.get() < 1_000)
            val last = clickable(awaitNode("Track 09999"))
            assertTrue(last.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await { selected.value == "track:9999" }
            assertTrue(clickable(awaitNode("Track 09999")).performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
            await { options == "track:9999" }
            tapRail(bottom = false)
            await { scroll.firstVisibleItemIndex == 0 && scroll.firstVisibleItemScrollOffset == 0 }
            awaitNode("Shuffle all")
            runBlocking { withContext(Dispatchers.Main) { scroll.scrollToItem(5_000, 12) } }
            await { scroll.firstVisibleItemIndex == 5_000 }
            // External scrolling moves the graphics layer without recomposing the rail.
            // Accessibility must still report the live position on the fixed touch target.
            instrumentation.waitForIdleSync()
            val middle = awaitNode("tracks scrollbar")
            assertEquals(rail, Rect().also { middle.getBoundsInScreen(it) })
            assertEquals(0.5f, middle.rangeInfo.current, 0.001f)
            instrumentation.runOnMainSync { selected.value = "track:5001" }
            await { scroll.firstVisibleItemIndex == 5_000 && scroll.firstVisibleItemScrollOffset == 12 }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testShortBrowserScrollbarPreservesGrabOffsetAndDragsToBothEnds() {
        val activity = startPlayer()
        val scroll = LazyListState()
        val tracks = demoTracks.take(6)
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        TrackMenuPane(PlayerGrid(maxWidth.value, maxHeight.value), tracks, null, false,
                            scroll, "", {}, {}, {}, {}, {})
                    }
                }
            }
            await { scroll.canScrollForward }
            val bounds = Rect().also { awaitNode("tracks scrollbar").getBoundsInScreen(it) }
            // Use the edge of the wide touch area, away from the slim visible pill.
            val x = (bounds.left + 2).toFloat()
            val grabY = bounds.exactCenterY()
            val downTime = SystemClock.uptimeMillis()
            fun send(action: Int, y: Float) {
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
                try {
                    instrumentation.sendPointerSync(event)
                } finally {
                    event.recycle()
                }
            }
            send(MotionEvent.ACTION_DOWN, grabY)
            try {
                awaitNode(tracks.first().title.first().toString())
                await { !scroll.canScrollBackward }
                send(MotionEvent.ACTION_MOVE, (bounds.bottom - 1).toFloat())
                await { !scroll.canScrollForward }
                send(MotionEvent.ACTION_MOVE, (bounds.top + 1).toFloat())
                await { !scroll.canScrollBackward }
            } finally {
                send(MotionEvent.ACTION_UP, (bounds.top + 1).toFloat())
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testShuffleAllUsesAppliedSearchAndReturnsToThePlayer() {
        val activity = startPlayer()
        try {
            click("Menu")
            click("All tracks")
            awaitNode("Shuffle all")
            search("tracks", "nonexistent title")
            awaitNode("No matching tracks")
            assertNull(find("Shuffle all"))
            search("tracks", "Quartz")
            awaitNode("Quartz")
            click("Shuffle all")
            awaitNode("Menu")
            awaitNode("Quartz")
            awaitNode("Pause")
            assertNull(find("Search tracks"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testCustomPlaylistDimsUnavailableTracks() {
        val activity = startPlayer()
        val available = TrackMenuEntry("Available song", "Artist", "Album")
        val unavailable = TrackMenuEntry("Unavailable song", "Artist", "Album", available = false)
        val playlist = SavedPlaylist("custom", "Custom", listOf(available.id, unavailable.id))
        val library = PlaylistLibrary(custom = listOf(playlist))
        val tracks = listOf(available, unavailable).associateBy { it.id }
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                        val inactivity = rememberBrowsingReturnInactivity(true, suspended = false) {}
                        PlaylistsPane(PlayerGrid(maxWidth.value, maxHeight.value), playlist.id, library,
                            tracks, null, false, inactivity, {}, { _, _, _ -> }, {}, {}, { _, _, _ -> }, {})
                    }
                }
            }
            assertTrackRowBrightness(available.title, 255)
            assertTrackRowBrightness(unavailable.title, 128)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testPortablePlaylistShowsMissingRowsShufflesDuplicatesAndConfirmsDeletion() {
        val activity = startPlayer()
        val source = "test-usb"
        val playlist = IndexedPlaylist(source, "test-uri", "test-file", "Road.m3u8",
            LibraryPath(source, emptyList(), emptyList()),
            "initial",
            listOf("song", null, "song"))
        val available = mutableStateOf(true)
        val deleted = AtomicInteger()
        val shuffled = java.util.concurrent.atomic.AtomicReference<List<String>>()
        val song = TrackMenuEntry("Song", "Artist", "Album", id = "song")
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                        val inactivity = rememberBrowsingReturnInactivity(true, suspended = false) {}
                        PlaylistsPane(PlayerGrid(maxWidth.value, maxHeight.value), playlist.id, PlaylistLibrary(),
                            mapOf(song.id to song), null, false, inactivity, {},
                            { _, _, _ -> }, {}, {}, { _, _, _ -> }, {},
                            portablePlaylists = listOf(playlist.copy(available = available.value)),
                            portableActions = PortablePlaylistActions(emptyList(), false, paths = {
                                listOf("song.wav", "missing.wav", "song.wav")
                            }) {
                                if (it is PortablePlaylistEdit.Delete) deleted.incrementAndGet()
                            },
                            onShuffleAll = { tracks, _ -> shuffled.set(tracks.map { it.id }) })
                    }
                }
            }
            assertTrackRowBrightness("Song", 255)
            assertTrackRowBrightness("missing.wav", 128)
            click("Shuffle all")
            assertEquals(listOf("song", "song"), shuffled.get())
            click("Playlist options")
            click("Delete")
            awaitNode("Delete ‘Road.m3u8’?")
            click("Cancel")
            assertEquals(0, deleted.get())
            click("Playlist options")
            click("Delete")
            awaitNode("Delete ‘Road.m3u8’?")
            click("Delete")
            assertEquals(1, deleted.get())
            instrumentation.runOnMainSync { available.value = false }
            await { find("Shuffle all") == null && find("missing.wav") != null }
            assertTrackRowBrightness("Song", 128)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testPlaylistExportMenusAreLimitedToCustomFavoritesAndFiles() {
        val activity = startPlayer()
        val local = SavedPlaylist("local", "Custom export")
        val portable = IndexedPlaylist("source", "uri", "location", "File export.m3u8",
            LibraryPath("source", emptyList(), emptyList()),
            "initial", emptyList())
        val unread = portable.copy(location = "unread", filename = "Unread.m3u8",
            available = false, contentsRead = false)
        val exported = java.util.concurrent.atomic.AtomicReference<Pair<String, String>>()
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val inactivity = rememberBrowsingReturnInactivity(true, suspended = false) {}
                        PlaylistsPane(PlayerGrid(maxWidth.value, maxHeight.value), null, PlaylistLibrary(custom = listOf(local)),
                            emptyMap(), null, false, inactivity, {}, { _, _, _ -> }, {}, {}, { _, _, _ -> }, {},
                            portablePlaylists = listOf(portable, unread),
                            portableActions = PortablePlaylistActions(emptyList(), false,
                                export = { id, name -> exported.set(id to name) }) {})
                    }
                }
            }
            fun longPress(label: String): Boolean =
                clickable(awaitNode(label)).performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)

            assertFalse(longPress("Recently added"))
            assertFalse(longPress("Recently played"))
            assertTrue(longPress("Favorites"))
            assertNotNull(awaitNode("Export playlist"))
            assertNull(find("Rename"))
            assertNull(find("Remove"))
            click("Export playlist")
            assertEquals(FAVORITES to "Favorites", exported.get())

            assertTrue(longPress(local.name))
            fun top(label: String) = Rect().also { awaitNode(label).getBoundsInScreen(it) }.top
            val exportTop = top("Export playlist")
            assertTrue(top("Rename") < exportTop)
            assertTrue(exportTop < top("Remove"))
            click("Export playlist")
            assertEquals(local.id to local.name, exported.get())

            assertTrue(longPress(portable.name))
            assertNotNull(awaitNode("Delete"))
            click("Export playlist")
            assertEquals(portable.id to portable.name, exported.get())

            assertTrue(longPress(unread.name))
            awaitNode("The playlist must be read before it can be exported.")
            assertNull(find("Export playlist"))
            assertEquals(portable.id to portable.name, exported.get())
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testTrackOptionsAndMenuReturnPreserveBrowserPosition() {
        val activity = startPlayer()
        try {
            click("Menu")
            click("All tracks")
            awaitNode("Amber")
            tapRail(bottom = true)
            awaitNode("Zenith")
            assertTrue(clickable(awaitNode("Zenith")).performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
            awaitNode("Track info")
            click("CLOSE")
            awaitNode("Zenith")
            click("Back")
            click("All tracks")
            awaitNode("Zenith")
            assertNull("Returning must retain the bottom of the list", find("Amber"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testSearchFromBottomResetsResultsAndSurvivesMenuReturn() {
        val activity = startPlayer()
        try {
            click("Menu")
            click("All tracks")
            awaitNode("Amber")
            tapRail(bottom = true)
            awaitNode("Zenith")
            search("tracks", "Quartz")
            awaitNode("Quartz")
            awaitNode("Cancel search")
            assertNull(find("Zenith"))
            click("Back")
            click("All tracks")
            awaitNode("Quartz")
            assertNull(find("Amber"))
            click("Search tracks")
            click("Show all")
            awaitNode("Amber")
            assertNull(find("Cancel search"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testMenuPagingYearsNavigationAndFreshOpening() {
        val activity = startPlayer()
        try {
            click("Menu")
            awaitNode("All tracks")
            click("Menu page 2")
            awaitNode("Years")
            swipeMenu(forward = true)
            awaitNode("Years")
            swipeMenu(forward = false)
            awaitNode("All tracks")
            swipeMenu(forward = false)
            awaitNode("All tracks")
            click("Menu page 2")
            click("Years")
            awaitNode("2024")
            click("2024")
            awaitNode("TRACKS")
            awaitNode("Journey")
            assertTrue(clickable(awaitNode("Journey")).performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
            awaitNode("Track info")
            click("CLOSE")
            awaitNode("TRACKS")
            click("Back")
            awaitNode("YEARS")
            click("Back")
            awaitNode("Years")
            assertNull(find("All tracks"))
            click("Settings")
            awaitNode("SETTINGS")
            click("Back")
            awaitNode("Years")
            click("Back")
            click("Menu")
            awaitNode("All tracks")
            assertNull(find("Years"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testYearsScrollbarsJumpWithoutFloatingIndicator() {
        val activity = startPlayer()
        try {
            click("Menu")
            click("Years")
            click("2020")
            assertScrollbarJumpWithoutIndicator("tracks", "Saffron", "S")
            click("Back")
            assertScrollbarJumpWithoutIndicator("years", "1982", "1")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testYearSearchScopeAndQueriesSurviveBackNavigation() {
        val activity = startPlayer()
        try {
            click("Menu")
            click("Years")
            awaitNode("years scrollbar")
            search("years", "2024")
            awaitNode("2024")
            assertNull(find("years scrollbar"))
            click("2024")
            awaitNode("Journey")
            awaitNode("Together")
            assertNull(find("tracks scrollbar"))
            search("tracks", "Journey")
            awaitNode("Journey")
            assertNull(find("Together"))
            click("Back")
            awaitNode("2024")
            assertNull(find("2020"))
            click("2024")
            awaitNode("Journey")
            assertNull(find("Together"))
            click("Cancel search")
            awaitNode("Together")
            assertNull(find("Cancel search"))
            click("Back")
            awaitNode("2024")
            awaitNode("Cancel search")
            assertNull(find("2020"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testCancelSearchClearsZeroMatchesAndIgnoresDismissedDraft() {
        val activity = startPlayer()
        try {
            click("Menu")
            click("All tracks")
            awaitNode("Amber")
            click("Search tracks")
            enterSearchDraft("nonexistent title")
            pressAt(12f, 24f, MotionEvent.ACTION_UP) {}
            awaitNode("Amber")
            assertNull(find("Cancel search"))

            search("tracks", "nonexistent title")
            val pill = Rect().also { awaitNode("Cancel search").getBoundsInScreen(it) }
            val empty = Rect().also { awaitNode("No matching tracks").getBoundsInScreen(it) }
            assertTrue("The empty message must be below the pill", empty.top >= pill.bottom)
            assertNull(find("tracks scrollbar"))
            click("Cancel search")
            awaitNode("Amber")
            awaitNode("tracks scrollbar")
            assertNull(find("Cancel search"))
            awaitNode("Search tracks")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testCancelSearchAppearsWhenAllFolderFilesMatch() {
        val activity = startPlayer()
        try {
            click("Menu")
            click("Menu page 2")
            click("Folders")
            click("Mix")
            awaitNode("Previous directory")
            search("folders and audio files", "song.mp3")
            val title = Rect().also { awaitNode("MIX").getBoundsInScreen(it) }
            val pill = Rect().also { awaitNode("Cancel search").getBoundsInScreen(it) }
            val result = Rect().also { awaitNode("2-song.mp3").getBoundsInScreen(it) }
            assertTrue("The pill must be between the directory title and its results",
                pill.top >= title.bottom && result.top >= pill.bottom)
            awaitNode("10-song.mp3")
            assertNull(find("Previous directory"))
            click("Cancel search")
            awaitNode("Previous directory")
            awaitNode("MIX")
            awaitNode("10-song.mp3")
            assertNull(find("Cancel search"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testGenreAlbumNavigationRestoresSearchAndOpensFullAlbum() {
        val activity = startPlayer()
        try {
            click("Menu")
            click("Genres")
            search("genres", "Alternative")
            click("Alternative Rock")
            click("Albums")
            search("albums", "Saffron")
            click("Saffron")
            click("Album Tracks")
            // Pebble qualifies this album. Asphalt belongs to a different genre.
            awaitNode("01 - Pebble")
            awaitNode("02 - Asphalt")
            click("Back")
            awaitNode("Play album")
            click("Back")
            awaitNode("Saffron")
            awaitNode("Cancel search")
            assertNull(find("Quartz"))
            click("Back")
            awaitNode("Search genre tracks")
            click("Back")
            awaitNode("Alternative Rock")
            awaitNode("Cancel search")
            assertNull(find("Acoustic"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    fun testPlayerMetadataLongPressOpensWholeTrackArtistFromFilteredCompilation() {
        val activity = startPlayer()
        try {
            click("Menu")
            click("Years")
            click("2024")
            search("tracks", "Journey")
            click("Journey")
            click("Pause")
            assertTrue(awaitNode("Back").performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
            awaitNode("Journey")

            val bounds = Rect().also { awaitNode("Artist options").getBoundsInScreen(it) }
            val x = bounds.left + bounds.width() / 10f
            val y = bounds.centerY().toFloat()
            pressAt(x, y, MotionEvent.ACTION_UP) {}
            pressAt(x, y, MotionEvent.ACTION_CANCEL) {}
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong())
            assertNull(find("Play all"))

            pressAt(x, y, MotionEvent.ACTION_UP) {
                awaitNode("Play all")
                awaitNode("SAFFRON")
            }
            awaitNode("Play")
            click("Tracks")
            awaitNode("ALL TRACKS")
            awaitNode("Amber")
            click("Back")
            click("Albums")
            awaitNode("Road collection")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            awaitNode("Play all")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            awaitNode("Journey")
            awaitNode("Play")

            assertTrue(awaitNode("Artist options").performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
            click("Play all")
            awaitNode("Amber")
            awaitNode("Pause")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun assertTrackRowBrightness(title: String, expected: Int) {
        val bounds = Rect().also { clickable(awaitNode(title)).getBoundsInScreen(it) }
        var brightest = 0
        repeat(20) {
            val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
            try {
                brightest = 0
                for (y in bounds.top until bounds.bottom) {
                    for (x in bounds.left until bounds.right) {
                        brightest = maxOf(brightest, red(screenshot.getPixel(x, y)))
                    }
                }
            } finally {
                screenshot.recycle()
            }
            if (brightest in (expected - 2)..(expected + 2)) return
            SystemClock.sleep(50)
        }
        assertEquals("Brightest text pixel in '$title' on black", expected.toDouble(), brightest.toDouble(), 2.0)
    }

    private fun pressAt(x: Float, y: Float, endAction: Int, whileHeld: () -> Unit) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            try {
                instrumentation.sendPointerSync(event)
            } finally {
                event.recycle()
            }
        }
        send(MotionEvent.ACTION_DOWN)
        try {
            whileHeld()
        } finally {
            send(endAction)
        }
    }

    private fun search(scope: String, query: String) {
        click("Search $scope")
        enterSearchDraft(query)
        click("Search")
    }

    private fun enterSearchDraft(query: String) {
        fun editable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isEditable) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { editable(it)?.let { found -> return found } }
            return null
        }
        var input: AccessibilityNodeInfo? = null
        await { input = instrumentation.uiAutomation.rootInActiveWindow?.let { editable(it) }; input != null }
        assertTrue(input!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
        }))
    }

    private fun swipeMenu(forward: Boolean) {
        val rect = Rect().also { awaitNode("Menu page 1").getBoundsInScreen(it) }
        val center = rect.centerX().toFloat()
        val y = rect.centerY() - 150f
        val start = center + if (forward) 170f else -170f
        val end = center - if (forward) 170f else -170f
        val down = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, start, y, 0))
        for (step in 1..12) {
            SystemClock.sleep(20)
            instrumentation.sendPointerSync(MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE,
                start + (end - start) * step / 12f, y, 0))
        }
        instrumentation.sendPointerSync(MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, end, y, 0))
        SystemClock.sleep(500)
        instrumentation.waitForIdleSync()
    }

    private fun startPlayer(): MainActivity {
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("reference_preview", true)) as MainActivity
        await { activity.hasWindowFocus() }
        return activity
    }

    private fun assertScrollbarJumpWithoutIndicator(scope: String, lastRow: String, indicator: String) {
        val rect = Rect().also { awaitNode("$scope scrollbar").getBoundsInScreen(it) }
        // The outgoing pane blocks touches until its crossfade finishes.
        SystemClock.sleep(PLAYER_PANE_FADE_DURATION_MS.toLong())
        assertNull(find(lastRow))
        pressAt(rect.centerX().toFloat(), (rect.bottom - 1).toFloat(), MotionEvent.ACTION_UP) {
            awaitNode(lastRow)
            assertNull("The $scope scrollbar must hide the floating indicator", find(indicator))
        }
    }

    private fun tapRail(bottom: Boolean, label: String = "tracks scrollbar") {
        val rect = Rect().also { awaitNode(label).getBoundsInScreen(it) }
        val x = rect.centerX().toFloat()
        val y = (if (bottom) rect.bottom - 1 else rect.top + 1).toFloat()
        val down = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        instrumentation.sendPointerSync(MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0))
        instrumentation.waitForIdleSync()
    }

    private fun click(label: String) {
        // Crossfades can invalidate an accessibility node between lookup and action.
        repeat(100) {
            if (find(label)?.let { clickable(it).performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true) {
                instrumentation.waitForIdleSync()
                return
            }
            SystemClock.sleep(100)
        }
        fail("Cannot click $label")
    }

    private fun clickable(initial: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var node = initial
        while (!node.isClickable && node.parent != null) node = node.parent
        return node
    }

    private fun find(label: String): AccessibilityNodeInfo? {
        fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.text?.toString()?.lineSequence()?.any { it == label } == true || node.contentDescription?.toString() == label) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it)?.let { found -> return found } }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let { visit(it) }
    }

    private fun awaitNode(label: String): AccessibilityNodeInfo {
        repeat(100) {
            find(label)?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("Screen did not expose $label")
    }

    private fun await(condition: () -> Boolean) {
        repeat(100) {
            var success = false
            instrumentation.runOnMainSync { success = condition() }
            if (success) return
            SystemClock.sleep(100)
        }
        throw AssertionError("Browser state did not settle")
    }
}
