package com.planogram.compliance.ui.components

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
internal fun CameraPreview(
    capturing: Boolean, error: (String) -> Unit, capture: (LifecycleCameraController) -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var ready by remember { mutableStateOf(false) }
    val camera = remember(context) {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
        }
    }
    DisposableEffect(owner, camera) {
        var active = true
        ready = false
        try {
            camera.bindToLifecycle(owner)
            val future = camera.initializationFuture
            future.addListener({
                if (active) {
                    try {
                        future.get()
                        ready = true
                    } catch (_: Exception) {
                        error("Camera could not start on this device.")
                    }
                }
            }, ContextCompat.getMainExecutor(context))
        } catch (_: RuntimeException) {
            error("Camera is unavailable or permission has changed.")
        }
        onDispose { active = false; camera.unbind() }
    }
    AndroidView(
        factory = { PreviewView(it).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            controller = camera
        } },
        modifier = Modifier.fillMaxWidth().height(320.dp),
    )
    PrimaryAction(if (capturing) "Capturing…" else "Capture display", ready && !capturing) { capture(camera) }
}
