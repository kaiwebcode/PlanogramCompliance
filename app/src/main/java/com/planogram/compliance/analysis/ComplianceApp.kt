package com.planogram.compliance.analysis

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.planogram.compliance.cv.Pg001TemplateAnalyzer
import org.opencv.core.Point
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComplianceApp(model: ComplianceViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler(state.step != Step.APPROVED || state.busy != null || state.isAligning) { model.back() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Planogram Compliance",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            "PG001 OpenCV Template Matching Workflow",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                navigationIcon = {
                    if (state.step != Step.APPROVED || state.isAligning) {
                        TextButton(onClick = model::reset, enabled = state.busy == null) {
                            Text("Restart")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            WorkflowStepper(state.step)
            Box(Modifier.weight(1f)) {
                when {
                    state.isAligning && state.actual != null -> AlignmentScreen(
                        bitmap = state.actual!!,
                        onConfirm = { corners -> model.analyze(corners) },
                        onCancel = { model.cancelAlignment() }
                    )
                    state.step == Step.APPROVED -> ApprovedScreen(state, model)
                    state.step == Step.CAPTURE -> CaptureScreen(state, model)
                    state.step == Step.RESULT -> ResultScreen(state, model)
                }
            }
        }
    }
}

@Composable
private fun WorkflowStepper(currentStep: Step) {
    val steps = listOf(
        Step.APPROVED to "Inputs",
        Step.CAPTURE to "Analysis",
        Step.RESULT to "Results"
    )
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        steps.forEachIndexed { index, (step, label) ->
            val isActive = currentStep == step
            val isCompleted = currentStep.ordinal > step.ordinal

            val containerColor = when {
                isActive -> MaterialTheme.colorScheme.primary
                isCompleted -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surface
            }
            val contentColor = when {
                isActive -> MaterialTheme.colorScheme.onPrimary
                isCompleted -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = containerColor,
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = if (isCompleted) "✓ ${index + 1}. $label" else "${index + 1}. $label",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                            color = contentColor
                        ),
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun ApprovedScreen(state: ComplianceState, model: ComplianceViewModel) {
    val context = LocalContext.current
    val enabled = state.busy == null
    var expandedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var expandedLabel by remember { mutableStateOf("") }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { model.uploadActualPhoto(it) }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success && pendingCameraUri != null) {
            model.uploadActualPhoto(pendingCameraUri!!)
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "PG001 Confectionery Display",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                    Text(
                        "Loaded from pg001 assets: expected_planogram.jpeg, actual_display.jpeg, geometry.json and PG001.json metadata.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                }
            }
        }

        // Expected Planogram
        item {
            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Expected Planogram (Approved)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        IconButton(onClick = {
                            state.expected?.let {
                                expandedBitmap = it
                                expandedLabel = "Expected Planogram"
                            }
                        }) {
                            Icon(Icons.Default.ZoomIn, contentDescription = "Zoom Expected Planogram")
                        }
                    }
                    state.expected?.let {
                        DisplayImage(it, "Expected Planogram", height = 220) {
                            expandedBitmap = it
                            expandedLabel = "Expected Planogram"
                        }
                    }
                }
            }
        }

        // Actual Display
        item {
            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Actual Retail Display Photo",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        if (state.isSample) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    "Sample Asset",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                    state.actual?.let {
                        DisplayImage(it, "Actual Retail Display", height = 220) {
                            expandedBitmap = it
                            expandedLabel = "Actual Retail Display"
                        }
                    }

                    // Photo Action Buttons: Capture Photo, Upload Photo, Restore Sample Photo
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    try {
                                        val photoFile = File.createTempFile("captured_actual_", ".jpg", context.cacheDir)
                                        val uri = FileProvider.getUriForFile(context, "com.planogram.compliance.fileprovider", photoFile)
                                        pendingCameraUri = uri
                                        cameraLauncher.launch(uri)
                                    } catch (ex: Exception) {
                                        model.error("Could not launch camera: ${ex.message}")
                                    }
                                },
                                enabled = enabled,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Capture Photo")
                            }

                            OutlinedButton(
                                onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                enabled = enabled,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Upload Photo")
                            }
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = model::restoreSamplePhoto,
                                enabled = enabled,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Restore Sample")
                            }

                            if (!state.isSample) {
                                OutlinedButton(
                                    onClick = model::startAlignment,
                                    enabled = enabled,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Align Frame")
                                }
                            }
                        }
                    }
                }
            }
        }

        // SKU Catalogue summary
        item {
            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "PG001 SKU Catalogue (${state.catalog.size} SKUs, 14 Facings)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        "Parsed directly from PG001.json (SKU101 through SKU106).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Feedback(state)
                Button(
                    onClick = {
                        model.continueToCapture()
                        model.analyze()
                    },
                    enabled = state.approvedReady && enabled,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Analyze Compliance")
                }
            }
        }
    }

    if (expandedBitmap != null) {
        AlertDialog(
            onDismissRequest = { expandedBitmap = null },
            title = { Text(expandedLabel) },
            text = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        expandedBitmap!!.asImageBitmap(),
                        contentDescription = expandedLabel,
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Fit
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { expandedBitmap = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun AlignmentScreen(
    bitmap: Bitmap,
    onConfirm: (List<Point>) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    var tl by remember { mutableStateOf(android.graphics.PointF(0.04f, 0.04f)) }
    var tr by remember { mutableStateOf(android.graphics.PointF(0.96f, 0.04f)) }
    var br by remember { mutableStateOf(android.graphics.PointF(0.96f, 0.96f)) }
    var bl by remember { mutableStateOf(android.graphics.PointF(0.04f, 0.96f)) }

    var selectedHandleIndex by remember { mutableIntStateOf(-1) }
    var rectifiedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showPreviewDialog by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Align Display Boundary", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                Text(
                    "Drag the 4 corner handles (TL, TR, BR, BL) to match the outer wooden shelf frame.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

            BoxWithConstraints(Modifier.matchParentSize()) {
                val viewWidth = constraints.maxWidth.toFloat()
                val viewHeight = constraints.maxHeight.toFloat()

                val imageAspect = bitmap.width.toFloat() / bitmap.height.toFloat()
                val viewAspect = viewWidth / viewHeight

                val (drawW, drawH) = if (imageAspect > viewAspect) {
                    viewWidth to (viewWidth / imageAspect)
                } else {
                    (viewHeight * imageAspect) to viewHeight
                }

                val offX = (viewWidth - drawW) / 2f
                val offY = (viewHeight - drawH) / 2f

                Image(
                    imageBitmap,
                    contentDescription = "Display Preview",
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Fit
                )

                val handleRadiusPx = 28f

                Canvas(
                    Modifier
                        .matchParentSize()
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    val pts = listOf(tl, tr, br, bl)
                                    var minIdx = 0
                                    var minVal = Float.MAX_VALUE
                                    pts.forEachIndexed { i, pt ->
                                        val hx = offX + pt.x * drawW
                                        val hy = offY + pt.y * drawH
                                        val dx = offset.x - hx
                                        val dy = offset.y - hy
                                        val dist = dx * dx + dy * dy
                                        if (dist < minVal) {
                                            minVal = dist
                                            minIdx = i
                                        }
                                    }
                                    selectedHandleIndex = minIdx
                                },
                                onDragEnd = { selectedHandleIndex = -1 },
                                onDragCancel = { selectedHandleIndex = -1 },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    if (selectedHandleIndex in 0..3) {
                                        val dxNorm = dragAmount.x / drawW
                                        val dyNorm = dragAmount.y / drawH
                                        when (selectedHandleIndex) {
                                            0 -> tl = android.graphics.PointF((tl.x + dxNorm).coerceIn(0f, tr.x - 0.05f), (tl.y + dyNorm).coerceIn(0f, bl.y - 0.05f))
                                            1 -> tr = android.graphics.PointF((tr.x + dxNorm).coerceIn(tl.x + 0.05f, 1f), (tr.y + dyNorm).coerceIn(0f, br.y - 0.05f))
                                            2 -> br = android.graphics.PointF((br.x + dxNorm).coerceIn(bl.x + 0.05f, 1f), (br.y + dyNorm).coerceIn(tr.y + 0.05f, 1f))
                                            3 -> bl = android.graphics.PointF((bl.x + dxNorm).coerceIn(0f, br.x - 0.05f), (bl.y + dyNorm).coerceIn(tl.y + 0.05f, 1f))
                                        }
                                    }
                                }
                            )
                        }
                ) {
                    val pTL = androidx.compose.ui.geometry.Offset(offX + tl.x * drawW, offY + tl.y * drawH)
                    val pTR = androidx.compose.ui.geometry.Offset(offX + tr.x * drawW, offY + tr.y * drawH)
                    val pBR = androidx.compose.ui.geometry.Offset(offX + br.x * drawW, offY + br.y * drawH)
                    val pBL = androidx.compose.ui.geometry.Offset(offX + bl.x * drawW, offY + bl.y * drawH)

                    val polyPath = androidx.compose.ui.graphics.Path().apply {
                        moveTo(pTL.x, pTL.y)
                        lineTo(pTR.x, pTR.y)
                        lineTo(pBR.x, pBR.y)
                        lineTo(pBL.x, pBL.y)
                        close()
                    }

                    drawPath(polyPath, color = Color(0x3300E676))
                    drawPath(polyPath, color = Color(0xFF00E676), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))

                    val handles = listOf(pTL to "TL", pTR to "TR", pBR to "BR", pBL to "BL")
                    handles.forEachIndexed { idx, (pos, _) ->
                        val isSel = idx == selectedHandleIndex
                        drawCircle(Color.Black, radius = handleRadiusPx + 4f, center = pos)
                        drawCircle(if (isSel) Color(0xFFFFD600) else Color(0xFF00E676), radius = handleRadiusPx, center = pos)
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            ) {
                Text("Cancel")
            }

            OutlinedButton(
                onClick = {
                    try {
                        val cvTL = Point(tl.x.toDouble() * bitmap.width, tl.y.toDouble() * bitmap.height)
                        val cvTR = Point(tr.x.toDouble() * bitmap.width, tr.y.toDouble() * bitmap.height)
                        val cvBR = Point(br.x.toDouble() * bitmap.width, br.y.toDouble() * bitmap.height)
                        val cvBL = Point(bl.x.toDouble() * bitmap.width, bl.y.toDouble() * bitmap.height)
                        val corners = listOf(cvTL, cvTR, cvBR, cvBL)
                        rectifiedPreviewBitmap = Pg001TemplateAnalyzer(context).rectifyPreview(bitmap, corners)
                        showPreviewDialog = true
                    } catch (_: Exception) {}
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Preview Warp")
            }

            Button(
                onClick = {
                    val cvTL = Point(tl.x.toDouble() * bitmap.width, tl.y.toDouble() * bitmap.height)
                    val cvTR = Point(tr.x.toDouble() * bitmap.width, tr.y.toDouble() * bitmap.height)
                    val cvBR = Point(br.x.toDouble() * bitmap.width, br.y.toDouble() * bitmap.height)
                    val cvBL = Point(bl.x.toDouble() * bitmap.width, bl.y.toDouble() * bitmap.height)
                    onConfirm(listOf(cvTL, cvTR, cvBR, cvBL))
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Confirm")
            }
        }
    }

    if (showPreviewDialog && rectifiedPreviewBitmap != null) {
        AlertDialog(
            onDismissRequest = { showPreviewDialog = false },
            title = { Text("Rectified Display Preview (1536x960)") },
            text = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        rectifiedPreviewBitmap!!.asImageBitmap(),
                        contentDescription = "Rectified Preview",
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Fit
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPreviewDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun CaptureScreen(state: ComplianceState, model: ComplianceViewModel) {
    LaunchedEffect(Unit) {
        if (state.step == Step.CAPTURE && state.findings.isEmpty()) {
            model.analyze()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(64.dp), strokeWidth = 6.dp)
            Text(
                text = state.busy ?: "Running OpenCV Template Matching…",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center
            )
            Text(
                text = "Executing template correlation, frame anchor validation, and empty slot detection.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Feedback(state)
        }
    }
}

@Composable
private fun ResultScreen(state: ComplianceState, model: ComplianceViewModel) {
    val totals = remember(state.findings) { state.findings.groupingBy(Finding::verdict).eachCount() }
    val matches = totals[Verdict.MATCH] ?: 0
    val mismatches = totals[Verdict.MISMATCH] ?: 0
    val uncertain = totals[Verdict.UNCERTAIN] ?: 0

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var expandedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var expandedLabel by remember { mutableStateOf("") }

    // If uncertainty or mismatch exists or alignment was uncertain, label score as "Confirmed Compliance"
    val scoreLabel = if (uncertain > 0 || mismatches > 0 || !state.alignmentReliable) "Confirmed Compliance" else "Compliance Score"

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Compliance Results (OpenCV)",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatCard("Matches", "$matches", Color(0xFF2ECC71), Modifier.weight(1f))
                        StatCard("Mismatches", "$mismatches", Color(0xFFFF5252), Modifier.weight(1f))
                        StatCard("Uncertain", "$uncertain", Color(0xFFFFB300), Modifier.weight(1f))
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    scoreLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                if (state.alignmentReliable && state.compliancePercent != null) {
                                    Text(
                                        "%.2f%%".format(state.compliancePercent),
                                        style = MaterialTheme.typography.headlineMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    )
                                    if (uncertain > 0) {
                                        Text(
                                            "($uncertain unverified positions)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                        )
                                    }
                                } else {
                                    Text(
                                        "N/A",
                                        style = MaterialTheme.typography.headlineMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    )
                                    Text(
                                        state.insufficientReason ?: "(Alignment Unreliable - Score Suppressed)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                            }
                            Button(onClick = model::reset) {
                                Text("Run Again")
                            }
                        }
                    }

                    // Provide Align Photo and Retake Photo actions when alignment fails
                    if (!state.alignmentReliable && state.actual != null) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = model::startAlignment,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Align Photo")
                            }

                            OutlinedButton(
                                onClick = model::reset,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Retake Photo")
                            }
                        }
                    }
                }
            }
        }

        // SKU Facing Summary Card (Expected vs Observed facings per SKU, distinguishing confirmed vs unresolved)
        if (state.skuSummaries.isNotEmpty()) {
            item {
                ElevatedCard(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "SKU Facings Summary (Expected vs Observed)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )

                        state.skuSummaries.forEach { summary ->
                            val statusColor = if (summary.observedFacings == summary.expectedFacings) Color(0xFF2ECC71) else Color(0xFFFF5252)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        summary.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        summary.sku,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    color = statusColor.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        "${summary.expectedFacings} Expected · ${summary.observedFacings} Observed",
                                        color = statusColor,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }

        item {
            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TabRow(selectedTabIndex = selectedTab) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text("Actual Display Photo") }
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text("Expected Planogram") }
                        )
                    }

                    if (selectedTab == 0 && state.actual != null) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Actual display image",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            IconButton(onClick = {
                                state.actual?.let {
                                    expandedBitmap = it
                                    expandedLabel = "Actual Display Photo"
                                }
                            }) {
                                Icon(Icons.Default.ZoomIn, contentDescription = "Zoom Actual Display")
                            }
                        }
                        DisplayImage(state.actual, "Actual Display", height = 240) {
                            expandedBitmap = it
                            expandedLabel = "Actual Display Photo"
                        }
                    } else if (selectedTab == 1 && state.expected != null) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Approved planogram reference", style = MaterialTheme.typography.labelSmall)
                            IconButton(onClick = {
                                state.expected?.let {
                                    expandedBitmap = it
                                    expandedLabel = "Expected Planogram (Zoomed)"
                                }
                            }) {
                                Icon(Icons.Default.ZoomIn, contentDescription = "Zoom Expected Planogram")
                            }
                        }
                        DisplayImage(state.expected, "Expected Planogram", height = 240) {
                            expandedBitmap = it
                            expandedLabel = "Expected Planogram (Zoomed)"
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Position Findings (${state.findings.size})",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        }

        items(state.findings) { result ->
            val verdictColor = when (result.verdict) {
                Verdict.MATCH -> Color(0xFF2ECC71)
                Verdict.MISMATCH -> Color(0xFFFF5252)
                Verdict.UNCERTAIN -> Color(0xFFFFB300)
            }
            OutlinedCard(
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            findingTitle(result),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Surface(
                            color = verdictColor.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                result.verdict.label,
                                color = verdictColor,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    if (result.expected != null || result.observed != null) {
                        Text(
                            "Expected: ${result.expected?.sku ?: "None"}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        val observedLabel = when {
                            result.observed?.presence == Presence.EMPTY -> "Visibly Empty Slot"
                            result.observed?.presence == Presence.UNKNOWN -> "Unverified"
                            else -> result.observed?.sku ?: "Unverified"
                        }
                        Text(
                            "Observed: $observedLabel",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        result.explanation,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Scope disclaimer
        item {
            Text(
                "Scope: Planned visible facings only; no stock quantity, price, promo tag, or barcode verification claimed.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
        }
    }

    if (expandedBitmap != null) {
        AlertDialog(
            onDismissRequest = { expandedBitmap = null },
            title = { Text(expandedLabel) },
            text = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        expandedBitmap!!.asImageBitmap(),
                        contentDescription = expandedLabel,
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Fit
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { expandedBitmap = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun StatCard(label: String, value: String, accentColor: Color, modifier: Modifier = Modifier) {
    Surface(
        color = accentColor.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = accentColor
            )
        }
    }
}

private fun findingTitle(result: Finding): String {
    val slot = result.expected ?: result.observed ?: return "Display coverage"
    val shelf = if (slot.position.shelf > 0) "Shelf ${slot.position.shelf}" else "Unknown shelf"
    val position = "Position ${slot.position.number}"
    return "$shelf · $position"
}

@Composable
private fun Feedback(state: ComplianceState) {
    val liveRegion = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    state.busy?.let {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(it, liveRegion, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
    state.error?.let {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = it,
                modifier = liveRegion.padding(12.dp),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun DisplayImage(
    bitmap: Bitmap,
    label: String,
    height: Int = 220,
    onClick: ((Bitmap) -> Unit)? = null
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    Box(
        Modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = onClick != null) { onClick?.invoke(bitmap) }
    ) {
        Image(
            image,
            contentDescription = label,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Fit
        )
    }
}
