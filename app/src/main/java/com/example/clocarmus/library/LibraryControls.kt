package com.example.clocarmus.library

import com.example.clocarmus.ui.ClocarmusAlertDialog as AlertDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.clocarmus.ClocarmusApplication
import kotlinx.coroutines.launch

@Composable
internal fun LibraryScanDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val repository = (context.applicationContext as ClocarmusApplication).library
    val snapshot by repository.state.collectAsState()
    val summary = snapshot.summary
    val reports by repository.diagnostics.collectAsState()
    val scope = rememberCoroutineScope()
    var cleanup by remember { mutableStateOf<Set<String>?>(null) }
    var copied by remember(reports) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (summary.running) "Scanning music…" else "Library scan") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("${snapshot.indexedTrackCount} tracks indexed\n${summary.added} added · ${summary.updated} updated\n${summary.missing} confirmed missing · ${summary.failures.size} failures")
            if (summary.elapsedMillis > 0) Text("Elapsed: ${String.format(java.util.Locale.getDefault(), "%.1f", summary.elapsedMillis / 1000.0)} seconds")
            if (summary.incomplete) Text("Scan incomplete or cancelled. Unvisited files are kept.")
            summary.failures.forEach { Text(it) }
            error?.let { Text(it) }
            TextButton(onClick = { repository.refresh() }) { Text("Rescan all sources") }
            reports.firstImport?.let { initial ->
                Text("First import pass: ${String.format(java.util.Locale.getDefault(), "%.1f", initial.elapsedMillis / 1000.0)} seconds · ${initial.added} added")
            }
            if (reports.latestScan != null) TextButton(onClick = {
                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Clocarmus scan diagnostics",
                    reports.exportText()))
                copied = true
            }) { Text(if (copied) "Diagnostics copied" else "Copy scan diagnostics") }
            if (summary.running) TextButton(onClick = { repository.cancel() }) { Text("Cancel scan") }
            val eligible = snapshot.records.filter { it.availability == Availability.MISSING && it.id !in snapshot.podcastExcludedIds }.map { it.id }.toSet()
            TextButton(enabled = eligible.isNotEmpty() && !summary.running, onClick = { cleanup = eligible }) { Text("Remove unavailable tracks (${eligible.size})") }
        } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
    cleanup?.let { ids -> AlertDialog(onDismissRequest = { cleanup = null },
        title = { Text("Remove ${ids.size} missing tracks?") },
        text = { Text("Remove these confirmed-missing records and their playlist, Favorites and history references. Music files are kept. Disconnected and inaccessible files are excluded.") },
        confirmButton = { TextButton(onClick = { scope.launch {
            try { repository.removeMissing(ids); cleanup = null }
            catch (exception: Exception) { error = exception.message ?: "Could not remove records"; cleanup = null }
        } }) { Text("Remove") } }, dismissButton = { TextButton(onClick = { cleanup = null }) { Text("Cancel") } }) }
}
