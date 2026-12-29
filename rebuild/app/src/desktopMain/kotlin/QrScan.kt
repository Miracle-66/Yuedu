package yuedu.app

import androidx.compose.runtime.Composable

@Composable
fun QrScanDialog(onResult: (String) -> Unit, onDismiss: () -> Unit) {
    // Desktop has no camera: receiving uses a pasted code or a discovered sender instead.
}
