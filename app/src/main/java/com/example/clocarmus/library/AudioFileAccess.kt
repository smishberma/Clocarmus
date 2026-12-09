package com.example.clocarmus.library

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** Open the selected document on an IO thread, keeping its original URI as the library identity. */
internal fun openAudioAsset(context: Context, uri: Uri): AssetFileDescriptor? {
    val resolver = context.contentResolver
    try {
        return resolver.openAssetFileDescriptor(uri, "r")
    } catch (failure: NullPointerException) {
        // On some Android builds ExternalStorageProvider fails when forwarding
        // the caller's identity to MediaStore. Let Android resolve the same
        // granted document, then open it directly as this app.
        if (Build.VERSION.SDK_INT < 29 || uri.authority != "com.android.externalstorage.documents") throw failure
        val mediaUri = MediaStore.getMediaUri(context, uri) ?: throw failure
        return resolver.openAssetFileDescriptor(mediaUri, "r")
    }
}
