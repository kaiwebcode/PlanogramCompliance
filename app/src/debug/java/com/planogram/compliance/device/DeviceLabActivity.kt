package com.planogram.compliance.device

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.LifecycleCameraController
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.planogram.compliance.domain.model.CaptureStage
import com.planogram.compliance.ui.components.*
import com.planogram.compliance.ui.theme.PlanogramComplianceTheme
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DeviceLabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PlanogramComplianceTheme { DeviceLab(onBack = ::finish) } }
    }
}

internal data class DeviceState(
    val photos: Map<CaptureStage, File> = emptyMap(),
    val capturing: Boolean = false,
    val cameraMessage: String? = null,
    val locating: Boolean = false,
    val locationMessage: String? = null,
    val hasAnchor: Boolean = false,
)

internal class DeviceLabModel(application: Application) : AndroidViewModel(application) {
    private val root = File(application.cacheDir, "device-feasibility")
    private val folder = File(root, UUID.randomUUID().toString())
    private val state = MutableStateFlow(DeviceState())
    val ui = state.asStateFlow()
    val rules = DevelopmentLocationRules()
    private var anchor: Location? = null
    private var pending: File? = null
    private var locationJob: Job? = null
    private var cleared = false

    init {
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        root.listFiles()?.filter { it.isDirectory && it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
    }

    fun cameraError(message: String) = state.update { it.copy(cameraMessage = message) }

    fun capture(camera: LifecycleCameraController, stage: CaptureStage) {
        if (pending != null || cleared) return
        if (!folder.mkdirs() && !folder.isDirectory) {
            cameraError("Could not create private storage for the photo.")
            return
        }
        val file = File(folder, "${stage.name.lowercase()}-${UUID.randomUUID()}.jpg")
        pending = file
        state.update { it.copy(capturing = true, cameraMessage = null) }
        try {
            camera.takePicture(
                ImageCapture.OutputFileOptions.Builder(file).build(),
                ContextCompat.getMainExecutor(getApplication()),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) = finishCapture(stage, file, true)
                    override fun onError(exception: ImageCaptureException) = finishCapture(stage, file, false)
                },
            )
        } catch (_: RuntimeException) {
            finishCapture(stage, file, false)
        }
    }

    private fun finishCapture(stage: CaptureStage, file: File, success: Boolean) {
        if (cleared || pending != file) {
            file.delete()
            return
        }
        pending = null
        if (success && file.length() > 0) {
            state.value.photos[stage]?.delete()
            state.update { it.copy(capturing = false, photos = it.photos + (stage to file)) }
        } else {
            file.delete()
            state.update { it.copy(capturing = false, cameraMessage = "Photo capture failed. Retry when the preview is ready.") }
        }
    }

    fun locate(setAnchor: Boolean) {
        if (locationJob?.isActive == true) return
        state.update { it.copy(locating = true, locationMessage = null) }
        locationJob = viewModelScope.launch {
            val manager = getApplication<Application>().getSystemService(LocationManager::class.java)
            val outcome = if (manager == null) FixOutcome(null, "Location service unavailable.") else currentFix(manager, rules)
            val fix = outcome.fix
            val reference = anchor
            val message = when {
                fix == null -> outcome.message
                setAnchor -> {
                    anchor = Location(fix)
                    "Test reference set. ${outcome.message}"
                }
                reference == null -> outcome.message
                else -> {
                    val distance = reference.distanceTo(fix)
                    val status = if (rules.withinRadius(distance)) "Within" else "Outside"
                    "$status ${rules.radiusMeters.toInt()} m of test reference · ${distance.toInt()} m away. ${outcome.message}"
                }
            }
            state.update { it.copy(locating = false, locationMessage = message, hasAnchor = anchor != null) }
        }
    }

    fun stopLocation() {
        locationJob?.cancel()
        state.update { if (it.locating) it.copy(locating = false, locationMessage = "Location request stopped.") else it }
    }

    override fun onCleared() {
        cleared = true
        folder.deleteRecursively()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceLab(onBack: () -> Unit, model: DeviceLabModel = viewModel()) {
    val state by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var stage by rememberSaveable { mutableStateOf(CaptureStage.BEFORE) }
    var cameraEnabled by rememberSaveable { mutableStateOf(false) }
    var retaking by rememberSaveable { mutableStateOf(false) }
    var permissionMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingAnchor by rememberSaveable { mutableStateOf(false) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraEnabled = granted
        if (!granted) permissionMessage = "Camera permission denied. You can enable it in app settings."
    }
    val locationPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        when {
            granted(context, Manifest.permission.ACCESS_FINE_LOCATION) -> model.locate(pendingAnchor)
            granted(context, Manifest.permission.ACCESS_COARSE_LOCATION) -> permissionMessage = "Approximate location granted. This test needs precise GPS."
            else -> permissionMessage = "Location permission denied. You can enable it in app settings."
        }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !granted(context, Manifest.permission.CAMERA)) cameraEnabled = false
            if (event == Lifecycle.Event.ON_STOP) model.stopLocation()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val oldPhoto = state.photos[stage]
    LaunchedEffect(oldPhoto) { if (oldPhoto != null) retaking = false }
    fun locationAction(anchor: Boolean) {
        permissionMessage = null
        pendingAnchor = anchor
        if (granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) model.locate(anchor)
        else locationPermissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Device feasibility") }, navigationIcon = {
            TextButton(onClick = onBack) { Text("Back") }
        })
    }) { padding ->
        Page(padding) {
            Heading("Camera and GPS", "Development only. Real photos stay on this device and are separate from mock analysis.")
            permissionMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Section {
                Text("Camera capture", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CaptureStage.entries.forEach { option ->
                        FilterChip(
                            selected = stage == option, enabled = !state.capturing,
                            onClick = { stage = option; retaking = false },
                            label = { Text(option.name.lowercase().replaceFirstChar(Char::uppercase)) },
                        )
                    }
                }
                if (oldPhoto != null && !retaking) {
                    AsyncImage(oldPhoto, "${stage.name.lowercase()} real photo", Modifier.fillMaxWidth().height(220.dp))
                    OutlinedButton(onClick = { retaking = true }) { Text("Retake ${stage.name.lowercase()} photo") }
                } else if (cameraEnabled) {
                    CameraPreview(state.capturing, model::cameraError) { camera -> model.capture(camera, stage) }
                } else {
                    PrimaryAction("Enable camera") {
                        permissionMessage = null
                        if (granted(context, Manifest.permission.CAMERA)) cameraEnabled = true
                        else cameraPermission.launch(Manifest.permission.CAMERA)
                    }
                }
                state.cameraMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("Before: ${if (CaptureStage.BEFORE in state.photos) "Captured" else "Pending"} · After: ${if (CaptureStage.AFTER in state.photos) "Captured" else "Pending"}")
            }
            Section {
                Text("GPS check-in test", style = MaterialTheme.typography.titleMedium)
                Text("Provisional limits: 100 m radius, ±50 m uncertainty, 30 s fix age and 30 s timeout.")
                if (state.locating) LinearProgressIndicator(Modifier.fillMaxWidth())
                PrimaryAction("Set test reference at current location", !state.locating) { locationAction(true) }
                OutlinedButton(onClick = { locationAction(false) }, enabled = !state.locating && state.hasAnchor) { Text("Check against test reference") }
                state.locationMessage?.let { Text(it) }
            }
        }
    }
}

private fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
