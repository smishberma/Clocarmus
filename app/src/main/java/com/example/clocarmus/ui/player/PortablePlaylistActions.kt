package com.example.clocarmus.ui.player

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.example.clocarmus.ui.ClocarmusAlertDialog as AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.example.clocarmus.library.LocalLibrary
import com.example.clocarmus.library.IndexedPlaylist
import com.example.clocarmus.library.PortablePlaylistEdit
import com.example.clocarmus.library.PortablePlaylistFiles
import com.example.clocarmus.ui.startup.OnboardingFolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class PortablePlaylistActions(
    val folders: List<OnboardingFolder>, val busy: Boolean,
    val export: ((id: String, name: String) -> Unit)? = null,
    val paths: suspend (IndexedPlaylist) -> List<String>? = { null },
    val submit: (PortablePlaylistEdit) -> Unit
)

internal fun IndexedPlaylist.fileLocation(folders: List<OnboardingFolder>): String {
    val folder = folders.firstOrNull { it.uri == source }?.name
    return (listOfNotNull(folder) + directory.names + filename).joinToString("/")
}

internal fun IndexedPlaylist.fileCaption(folders: List<OnboardingFolder>): String {
    val path = fileLocation(folders)
    return if (available) path else "Unavailable · $path"
}

@Composable
internal fun rememberPortablePlaylistActions(repository: LocalLibrary): PortablePlaylistActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by repository.sourceConfiguration.collectAsState()
    val folders = config?.folders.orEmpty()
    val files = remember(context) { PortablePlaylistFiles(context) }
    var busy by remember { mutableStateOf(false) }
    var permissionRequest by remember { mutableStateOf<PortablePlaylistEdit?>(null) }
    var pendingPicker by remember { mutableStateOf<PortablePlaylistEdit?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingExport by rememberSaveable { mutableStateOf<String?>(null) }
    var exportMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var exportFailed by rememberSaveable { mutableStateOf(false) }
    val writeFlag = Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    fun submit(edit: PortablePlaylistEdit, grant: Boolean = false) {
        busy = true
        scope.launch {
            try {
                val granted = withContext(Dispatchers.IO) {
                    if (grant) context.contentResolver.takePersistableUriPermission(Uri.parse(edit.source), writeFlag)
                    files.hasWriteGrant(edit.source)
                }
                if (granted) repository.editPortablePlaylist(edit) else permissionRequest = edit
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                error = if (exception is SecurityException) "Write access was denied or is no longer available."
                    else exception.message ?: "Could not change the playlist file."
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val edit = pendingPicker
        pendingPicker = null
        val data = result.data
        if (edit != null) {
            if (result.resultCode == Activity.RESULT_OK && data?.data?.toString() == edit.source &&
                data.flags and writeFlag != 0) submit(edit, grant = true)
            else error = "Write access was not granted. Select the same library folder to edit this playlist."
        }
    }

    permissionRequest?.let { edit ->
        val folder = folders.firstOrNull { it.uri == edit.source }
        AlertDialog(onDismissRequest = { permissionRequest = null }, title = { Text("Allow playlist changes") },
            text = { Text("Choose ‘${folder?.name ?: "the configured library folder"}’ in Android’s folder picker to grant write access.") },
            confirmButton = {
                TextButton(onClick = {
                    permissionRequest = null
                    pendingPicker = edit
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or writeFlag or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    )
                    if (Build.VERSION.SDK_INT >= 26) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse(edit.source))
                    try { picker.launch(intent) }
                    catch (_: ActivityNotFoundException) {
                        pendingPicker = null
                        error = "No system folder picker is available."
                    }
                }) { Text("Choose folder") }
            },
            dismissButton = { TextButton(onClick = { permissionRequest = null }) { Text("Cancel") } })
    }
    error?.let { message ->
        AlertDialog(onDismissRequest = { error = null }, title = { Text("Playlist change failed") },
            text = { Text(message) }, confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } })
    }
    val exportMime = MimeTypeMap.getSingleton().getMimeTypeFromExtension("m3u8") ?: "application/octet-stream"
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(exportMime)) { uri ->
        val id = pendingExport
        pendingExport = null
        if (id != null && uri != null) {
            busy = true
            scope.launch {
                try {
                    repository.exportPlaylist(id, uri)
                    exportFailed = false
                    exportMessage = "Keep the music files in the matching folder structure beside the exported playlist. " +
                        "For example, Music/Rock/Song.mp3 looks for the file under the folder containing the playlist."
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (exception: Exception) {
                    exportFailed = true
                    exportMessage = if (exception is SecurityException) "The selected destination is no longer writable."
                        else exception.message ?: "Could not write the playlist file."
                } finally {
                    busy = false
                }
            }
        }
    }
    exportMessage?.let { message ->
        AlertDialog(onDismissRequest = { exportMessage = null },
            title = { Text(if (exportFailed) "Playlist export failed" else "Playlist exported") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { exportMessage = null }) { Text("OK") } })
    }
    val blocked = busy || permissionRequest != null || pendingPicker != null || pendingExport != null
    return PortablePlaylistActions(folders, blocked, paths = repository::playlistPaths, export = { id, name ->
        if (!blocked) {
            pendingExport = id
            val stem = name.map { if (it < ' ' || it in "<>:\"/\\|?*") '_' else it }.joinToString("").trim()
            try {
                exportPicker.launch("${stem.ifBlank { "Playlist" }}.m3u8")
            } catch (_: ActivityNotFoundException) {
                pendingExport = null
                exportFailed = true
                exportMessage = "No system file picker is available."
            }
        }
    }) { edit ->
        if (!blocked) submit(edit)
    }
}
