package com.example.clocarmus

import android.app.Application
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.clocarmus.library.LocalLibrary
import com.example.clocarmus.library.PODCAST_DIRECTORY_PREFS
import com.example.clocarmus.playback.PlaybackController
import com.example.clocarmus.playback.PlaybackHost
import com.example.clocarmus.playback.PodcastHistory
import com.example.clocarmus.ui.startup.OnboardingFolder
import com.example.clocarmus.ui.startup.saveOnboarding
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.clocarmus.ui.player.PlaylistLibrary
import com.example.clocarmus.ui.player.loadPlaylists
import com.example.clocarmus.ui.startup.OnboardingState
import com.example.clocarmus.ui.startup.loadOnboarding
import com.example.clocarmus.ui.startup.StartupSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn

class ClocarmusApplication : Application() {
    private val playbackDelegate = lazy { com.example.clocarmus.playback.PlaybackController(this) }
    internal val playback by playbackDelegate
    internal fun existingPlayback() = if (playbackDelegate.isInitialized()) playback else null

    private val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val podcastPrefs by lazy { getSharedPreferences(PODCAST_DIRECTORY_PREFS, MODE_PRIVATE) }
    private val modePrefs by lazy { getSharedPreferences("player-mode", MODE_PRIVATE) }
    private val podcastLibraryDelegate = lazy { LocalLibrary(this, podcasts = true) }
    internal val podcastLibrary by podcastLibraryDelegate
    internal val library by lazy {
        LocalLibrary(this, podcastLocations = { source ->
            if (podcastLibraryDelegate.isInitialized()) podcastLibrary.podcastLocations(source) else emptySet()
        }, beforeStartup = {
            if (loadOnboarding(podcastPrefs).folders.isNotEmpty()) podcastLibrary.state.first { it.ready }
        })
    }
    internal val podcastPlayback by lazy { PlaybackController(this, podcastLibrary, podcastHistory = PodcastHistory(this)) }
    internal var podcastMode by mutableStateOf(false)
        private set
    internal var podcastDirectory by mutableStateOf<OnboardingFolder?>(null)
        private set
    internal var openPodcastBrowser by mutableStateOf(false)
        private set
    private var playbackHost: PlaybackHost? = null
    private var startupAttempt: Job? = null
    private var startupPolicyClaimed = false

    internal val activePlayback get() = if (podcastMode) podcastPlayback else playback

    internal fun attachPlaybackHost(host: PlaybackHost) {
        playbackHost = host
        activePlayback.hostReady(host)
    }

    internal fun detachPlaybackHost(host: PlaybackHost) {
        if (playbackHost !== host) return
        activePlayback.hostDestroyed()
        playbackHost = null
    }

    internal fun switchPodcastMode(enabled: Boolean, showBrowser: Boolean = false) {
        if (enabled == podcastMode || (enabled && podcastDirectory == null)) return
        startupPolicyClaimed = true
        startupAttempt?.cancel()
        activePlayback.leaveMode()
        podcastMode = enabled
        openPodcastBrowser = enabled && (showBrowser || !modePrefs.getBoolean("openedPodcasts", false))
        val mode = modePrefs.edit().putBoolean("podcasts", enabled)
        if (enabled) mode.putBoolean("openedPodcasts", true)
        mode.apply()
        if (enabled) podcastLibrary.refresh()
        playbackHost?.let { activePlayback.hostReady(it); it.publish() }
    }

    internal fun consumePodcastBrowserRequest() { openPodcastBrowser = false }

    internal fun applyStartupPlaybackPolicy(eligibleLaunch: Boolean) {
        if (startupPolicyClaimed) return
        startupPolicyClaimed = true
        val playback = activePlayback
        startupAttempt = processScope.launch {
            val enabled = withContext(Dispatchers.IO) {
                getSharedPreferences("player-settings", MODE_PRIVATE).getBoolean("autoplay", false)
            }
            playback.startupAutoplay(enabled && eligibleLaunch)
        }
    }

    internal suspend fun setPodcastDirectory(folder: OnboardingFolder) {
        withContext(Dispatchers.IO) {
            saveOnboarding(podcastPrefs, OnboardingState(completed = true, folders = listOf(folder)))
        }
        podcastDirectory = folder
        podcastLibrary.refresh()
    }

    // The first panel starts the decode. The process keeps one copy for all later panels.
    internal val gradientPanelArtwork by lazy {
        flow { emit(BitmapFactory.decodeResource(resources, R.drawable.collections_panel)?.asImageBitmap()) }
            .stateIn(CoroutineScope(Dispatchers.IO), SharingStarted.Lazily, null)
    }

    internal lateinit var startup: StartupSession<PlaylistLibrary>
        private set

    internal var onboarding = OnboardingState()
        private set

    internal fun completeOnboarding(state: OnboardingState, skipped: Boolean, records: List<com.example.clocarmus.library.LibraryRecord>) {
        if (onboarding.completed) return
        onboarding = state
        if (!skipped && state.folders.isNotEmpty()) playback.initializeAfterOnboarding(state, records)
    }

    override fun onCreate() {
        super.onCreate()
        podcastDirectory = loadOnboarding(podcastPrefs).folders.singleOrNull()
        podcastMode = podcastDirectory != null && modePrefs.getBoolean("podcasts", false)
        processScope.launch {
            androidx.compose.runtime.snapshotFlow { podcastDirectory != null }.first { it }
            var coverage = emptySet<String>()
            var source: String? = null
            podcastLibrary.state.collect { snapshot ->
                if (snapshot.summary.running) return@collect
                val nextSource = podcastDirectory?.uri
                val nextCoverage = nextSource?.let(podcastLibrary::podcastLocations).orEmpty()
                if (source != nextSource || coverage != nextCoverage) {
                    source = nextSource
                    coverage = nextCoverage
                    library.refreshPodcastSeparation()
                }
            }
        }
        startup = StartupSession(CoroutineScope(SupervisorJob() + Dispatchers.IO), PlaylistLibrary()) {
            // Only local readiness belongs here; discovery must not hold branding.
            onboarding = loadOnboarding(getSharedPreferences("onboarding", Context.MODE_PRIVATE))
            com.example.clocarmus.ui.startup.finishPendingLibraryReset(this)
            onboarding = loadOnboarding(getSharedPreferences("onboarding", Context.MODE_PRIVATE))
            loadPlaylists(getSharedPreferences("demo-playlists", Context.MODE_PRIVATE))
        }
    }
}
