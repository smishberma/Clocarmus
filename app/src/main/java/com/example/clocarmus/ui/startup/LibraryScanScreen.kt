package com.example.clocarmus.ui.startup

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.*
import com.example.clocarmus.R
import com.example.clocarmus.library.ScanSummary
import com.example.clocarmus.ui.player.CollectionsButton
import com.example.clocarmus.ui.player.PlayerGrid
import com.example.clocarmus.ui.player.PlayerLabel
import com.example.clocarmus.ui.player.observeBrowsingTouches
import com.example.clocarmus.ui.player.rememberBrowsingReturnInactivity
import com.example.clocarmus.ui.theme.InterFontFamily
import java.util.Locale

internal fun ScanSummary.needsAttention() = cancelled || incomplete || failures.isNotEmpty()

/** One proportional onboarding canvas, independent of the normal player's two panes. */
@Composable
internal fun LibraryScanScreen(summary: ScanSummary, indexed: Int, active: Boolean, cancelling: Boolean,
                               saving: Boolean, preview: Boolean, onCancel: () -> Unit,
                               onRescan: () -> Unit, onContinue: () -> Unit) {
    val inactivity = rememberBrowsingReturnInactivity(!active && !saving && !preview, false,
        timeoutMillis = 10_000, onReturn = onContinue)
    LaunchedEffect(active, saving) {
        if (!active && !saving) inactivity.trackSelected() else inactivity.cancel()
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).observeBrowsingTouches(inactivity),
        contentAlignment = Alignment.Center) {
        val s = minOf(maxWidth.value / 2000f, maxHeight.value / 1236f)
        fun place(x: Float, y: Float, w: Float, h: Float) = Modifier.offset((x*s).dp, (y*s).dp).size((w*s).dp, (h*s).dp)
        Box(Modifier.size((2000*s).dp, (1236*s).dp)) {
            Box(place(545f, 247f, 910f, 688f).background(Color(0xff29282e), RoundedCornerShape((106*s).dp)))
            Image(painterResource(R.drawable.scan_library_scan_icon), null, place(969f, 294f, 63f, 66f))
            val title = when {
                saving -> "Finishing setup…"
                cancelling -> "Cancelling scan…"
                active -> "Scanning music…"
                summary.cancelled -> "Scan cancelled"
                !summary.needsAttention() -> "Scan complete"
                else -> "Errors found"
            }
            PlayerLabel(title, place(625f, 413f, 770f, 75f), 54*s, Alignment.CenterStart)
            Column(place(625f, 539f, 750f, 210f).verticalScroll(rememberScrollState())) {
                val lines = listOf("$indexed tracks indexed", "${summary.added} added - ${summary.updated} updated",
                    "${summary.missing} confirmed missing - ${summary.failures.size} failures") +
                    listOf("Elapsed: ${String.format(Locale.getDefault(), "%.1f", summary.elapsedMillis / 1000.0)} seconds") +
                    (if (!active && summary.incomplete) listOf("Scan incomplete. Unvisited files are kept.") else emptyList()) +
                    (if (!active) summary.failures else emptyList())
                lines.forEach { text ->
                    // Details wrap naturally; the viewport scrolls without moving the actions.
                    Text(text, color = Color.White,
                        fontFamily = InterFontFamily,
                        fontSize = with(LocalDensity.current) { (36*s).dp.toSp() })
                }
            }
            @Composable fun action(label: String, x: Float, click: () -> Unit) {
                Box(place(x, 773f, 308f, 83f)) {
                    CollectionsButton(label, PlayerGrid(1000*s*308/419, 1236*s*308/419), 0f, 0f,
                        originalArtwork = true, onClick = click)
                }
            }
            if (active) action(if (cancelling) "Cancelling…" else "Cancel", 848f) { if (!cancelling && !saving) onCancel() }
            else {
                action("Rescan", 650f) { if (!saving) { inactivity.cancel(); onRescan() } }
                action("Continue", 1045f) { if (!saving) { inactivity.cancel(); onContinue() } }
            }
            val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.welcome_loading))
            LottieAnimation(composition, isPlaying = active && !saving,
                iterations = LottieConstants.IterateForever,
                modifier = place(818f, 923f, 364f, 364f).semantics { contentDescription = if (active) "Scanning" else "Scan finished" })
        }
    }
}
