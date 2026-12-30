package com.example.clocarmus.ui.startup

import androidx.activity.compose.BackHandler
import com.example.clocarmus.ui.ClocarmusAlertDialog as AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.example.clocarmus.ClocarmusApplication
import com.example.clocarmus.library.LibraryRecord
import com.example.clocarmus.library.LocalLibrary
import com.example.clocarmus.library.ScanSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun WelcomeScanGate(
    bypass: Boolean,
    preview: String?,
    repositoryOverride: LocalLibrary? = null,
    onFinish: suspend (List<LibraryRecord>) -> Unit
) {
    val context = LocalContext.current
    val repository = remember(context) { repositoryOverride ?: (context.applicationContext as ClocarmusApplication).library }
    val snapshot by repository.state.collectAsState()
    var target by remember { mutableLongStateOf(0) }
    var cancelRequested by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val latestFinish by rememberUpdatedState(onFinish)
    fun finish() {
        if (saving || finished || error != null) return
        saving = true
        val records = if (bypass) emptyList() else snapshot.records
        scope.launch {
            try { latestFinish(records); finished = true }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (exception: Exception) { error = exception.message ?: "Could not save setup. Please try again." }
            finally { saving = false }
        }
    }
    LaunchedEffect(Unit) {
        if (preview == null) {
            if (bypass) finish() else target = repository.onboardingScan()
        }
    }
    val summary = if (preview != null) ScanSummary(added = if (preview == "scan-errors") 1468 else 0,
        missing = if (preview == "scan-errors") 2 else 0,
        failures = if (preview == "scan-errors") listOf("Unable to read audio metadata", "Source unavailable") else emptyList(),
        cancelled = preview == "scan-cancelled", running = preview == "loading" || preview == "scan") else snapshot.summary
    val applicable = target > 0 && (summary.passId >= target ||
        (snapshot.ready && summary.passId == 0L && summary.needsAttention()))
    val active = if (preview != null) summary.running else bypass || !applicable || summary.running
    LaunchedEffect(summary, applicable, cancelRequested) {
        if (preview == null && applicable) {
            if (cancelRequested && summary.running) repository.cancel()
            if (!summary.running && !summary.needsAttention() && !cancelRequested && error == null) finish()
        }
    }
    fun cancel() {
        if (!saving && !cancelRequested) {
            cancelRequested = true
            if (applicable && summary.running && preview == null) repository.cancel()
        }
    }
    BackHandler { if (active) cancel() else finish() }
    LibraryScanScreen(if (cancelRequested && !active) summary.copy(cancelled = true) else summary, if (preview != null) { if (summary.running) 1470 else 1468 } else snapshot.indexedTrackCount,
        active, cancelRequested && active, saving || error != null, preview != null, ::cancel,
        onRescan = {
            cancelRequested = false
            if (preview == null) target = repository.onboardingScan(retry = true)
        }, onContinue = ::finish)
    error?.let { message ->
        AlertDialog(onDismissRequest = { error = null }, title = { Text("Setup could not finish") },
            text = { Text(message) }, confirmButton = { TextButton(onClick = { error = null; finish() }) { Text("Retry") } })
    }
}
