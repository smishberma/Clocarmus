package com.example.clocarmus.ui.player

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.example.clocarmus.ClocarmusApplication
import com.example.clocarmus.ui.startup.OnboardingFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberPodcastDirectoryPicker(onSelected: () -> Unit): () -> Unit {
    val activity = LocalContext.current
    val owner = activity.applicationContext as ClocarmusApplication
    val scope = rememberCoroutineScope()
    val selected = rememberUpdatedState(onSelected)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            try {
                val folder = withContext(Dispatchers.IO) {
                    val resolver = activity.contentResolver
                    resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    val id = DocumentsContract.getTreeDocumentId(uri)
                    val document = DocumentsContract.buildDocumentUriUsingTree(uri, id)
                    val name = resolver.query(document, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                        null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                    OnboardingFolder(uri.toString(), name ?: id, name ?: id)
                }
                owner.setPodcastDirectory(folder)
                selected.value()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(activity, "Could not open the podcast directory", Toast.LENGTH_LONG).show()
            }
        }
    }
    return { launcher.launch(owner.podcastDirectory?.uri?.let(Uri::parse)) }
}
