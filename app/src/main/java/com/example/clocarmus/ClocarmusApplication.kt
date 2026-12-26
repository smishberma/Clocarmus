package com.example.clocarmus

import android.app.Application
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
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
import kotlinx.coroutines.flow.stateIn

class ClocarmusApplication : Application() {
    private val playbackDelegate = lazy { com.example.clocarmus.playback.PlaybackController(this) }
    internal val playback by playbackDelegate
    internal fun existingPlayback() = if (playbackDelegate.isInitialized()) playback else null

    internal val library by lazy { com.example.clocarmus.library.LocalLibrary(this) }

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
        startup = StartupSession(CoroutineScope(SupervisorJob() + Dispatchers.IO), PlaylistLibrary()) {
            // Only local readiness belongs here; discovery must not hold branding.
            onboarding = loadOnboarding(getSharedPreferences("onboarding", Context.MODE_PRIVATE))
            com.example.clocarmus.ui.startup.finishPendingLibraryReset(this)
            onboarding = loadOnboarding(getSharedPreferences("onboarding", Context.MODE_PRIVATE))
            loadPlaylists(getSharedPreferences("demo-playlists", Context.MODE_PRIVATE))
        }
    }
}
