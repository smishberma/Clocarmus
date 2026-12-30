package com.example.clocarmus.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

@Composable
internal fun ClocarmusAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    val dimming = LocalInactivityDimming.current
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            if (dimming != null) {
                val window = (LocalView.current.parent as DialogWindowProvider).window
                DisposableEffect(window, dimming) {
                    val detach = dimming.attach(window)
                    onDispose { detach() }
                }
            }
            confirmButton()
        },
        modifier = if (dimming == null) Modifier else
            Modifier.clip(AlertDialogDefaults.shape).inactivityOverlay(dimming),
        dismissButton = dismissButton,
        title = title,
        text = text,
    )
}
