package com.planogram.compliance.analysis

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.LifecycleCameraController
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.planogram.compliance.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class Step { APPROVED, CAPTURE, RESULT }
internal const val MAX_REFERENCES = 8

internal enum class ActiveDataset(val label: String, val description: String) {
    ACG972("ACG972 Cooking & Olive Oil", "BAKING NEEDS & HL DRY GROCERY (39 SKUs, 6 Shelves)"),
    ACH025("ACH025 Real Retail", "Cereal Display (SIFT + RANSAC Baseline)"),
    AEB905("AEB905 Health & Beauty", "Organic Tea & Honey Display (48 Catalogue SKUs, 6 Shelves)"),
    PG001("PG001 Confectionery", "Confectionery Display (Template Matching Regression Fixture)")
}

internal data class ComplianceState(
    val selectedDisplayId: String? = null,
    val selectedStore: String? = null,
    val selectedDisplayNumber: Int? = null,
    val totalDisplaysCount: Int = 114,
    val activeDataset: ActiveDataset = ActiveDataset.ACG972,
    val step: Step = Step.APPROVED,
    val expected: Bitmap? = null,
    val actual: Bitmap? = null,
    val catalog: List<Sku> = emptyList(),
    val references: Map<String, Bitmap> = emptyMap(),
    val findings: List<Finding> = emptyList(),
    val skuSummaries: List<SkuFacingSummary> = emptyList(),
    val alignmentReliable: Boolean = true,
    val compliancePercent: Double? = null,
    val familyCompliancePercent: Double? = null,
    val extraFacings: Int = 0,
    val insufficientReason: String? = null,
    val busy: String? = null,
    val error: String? = null,
    val isSample: Boolean = false,
    val isAligning: Boolean = false
) {
    val approvedReady get() = expected != null && catalog.isNotEmpty()
}

internal class ComplianceViewModel(private val app: Application) : AndroidViewModel(app) {
    private val mutableState = MutableStateFlow(ComplianceState())
    val state = mutableState.asStateFlow()
    private var pendingPhoto: File? = null

    init {
        // Do not load ACG972 sample by default so selected dynamic displays load correctly from Room.
    }

    fun error(message: String) = mutableState.update { it.copy(error = message) }

    fun loadDynamicDisplay(
        displayId: String,
        store: String,
        displayIndex: Int? = null,
        totalDisplays: Int? = null
    ) {
        android.util.Log.d("ComplianceVM", "loadDynamicDisplay called for DisplayID=$displayId, Store=$store, index=$displayIndex")
        val database = com.planogram.compliance.data.room.AppDatabase.getDatabase(app)
        val repository = com.planogram.compliance.data.room.DisplayRepository(database.displayDao(), database.skuDao())
        work("Loading display $displayId ($store) from Room…", "Could not load display $displayId.") {
            val allDisplays = repository.getAllDisplaysList()
            val calculatedIndex = displayIndex?.takeIf { it > 0 }
                ?: (allDisplays.indexOfFirst { it.displayId == displayId && it.store == store }.takeIf { it >= 0 }?.plus(1))
            val totalCount = totalDisplays?.takeIf { it > 0 } ?: allDisplays.size.takeIf { it > 0 } ?: 114

            val displayWithSkus = repository.getDisplayWithSkus(displayId, store)
            if (displayWithSkus != null) {
                val display = displayWithSkus.display
                val skus = displayWithSkus.skus
                android.util.Log.d("ComplianceVM", "Successfully fetched DisplayID=${display.displayId}, Store=${display.store}, Planogram=${display.planogram}, AfterImage=${display.afterImagePath}, SKU count=${skus.size}")

                val expectedBitmap = withContext(Dispatchers.IO) {
                    try {
                        val url = display.planogram
                        if (!url.isNullOrBlank()) {
                            android.util.Log.d("ComplianceVM", "Downloading expected planogram image from URL: $url")
                            val conn = java.net.URL(url).openConnection()
                            conn.connectTimeout = 15000
                            conn.readTimeout = 15000
                            conn.getInputStream().use { stream ->
                                BitmapFactory.decodeStream(stream)
                            }
                        } else null
                    } catch (e: Exception) {
                        android.util.Log.e("ComplianceVM", "Failed to download planogram image", e)
                        null
                    }
                }

                val actualBitmap = withContext(Dispatchers.IO) {
                    try {
                        val url = display.afterImagePath
                        if (!url.isNullOrBlank()) {
                            android.util.Log.d("ComplianceVM", "Downloading actual afterimage photo from URL: $url")
                            val conn = java.net.URL(url).openConnection()
                            conn.connectTimeout = 15000
                            conn.readTimeout = 15000
                            conn.getInputStream().use { stream ->
                                BitmapFactory.decodeStream(stream)
                            }
                        } else null
                    } catch (e: Exception) {
                        android.util.Log.e("ComplianceVM", "Failed to download afterimage photo", e)
                        null
                    }
                }

                val catalogList = skus.map { sku ->
                    Sku(
                        id = sku.articleNo ?: sku.sku ?: "SKU-${sku.id}",
                        name = sku.sku ?: sku.category3 ?: "SKU ${sku.articleNo}",
                        visualNotes = "Category: ${sku.category3} | ArticleNo: ${sku.articleNo}",
                        upcCode = null,
                        articleNo = sku.articleNo,
                        available = true
                    )
                }

                mutableState.update {
                    it.copy(
                        selectedDisplayId = displayId,
                        selectedStore = store,
                        selectedDisplayNumber = calculatedIndex,
                        totalDisplaysCount = totalCount,
                        expected = expectedBitmap,
                        actual = actualBitmap,
                        catalog = catalogList,
                        findings = emptyList(),
                        skuSummaries = emptyList(),
                        compliancePercent = null,
                        familyCompliancePercent = null,
                        step = Step.APPROVED,
                        isSample = false,
                        alignmentReliable = true,
                        isAligning = false,
                        error = null
                    )
                }
            } else {
                android.util.Log.e("ComplianceVM", "Error: Display $displayId ($store) not found in Room database!")
            }
        }
    }

    fun selectDataset(dataset: ActiveDataset) {
        if (state.value.busy != null || state.value.activeDataset == dataset) return
        mutableState.update {
            it.copy(
                activeDataset = dataset,
                step = Step.APPROVED,
                findings = emptyList(),
                skuSummaries = emptyList(),
                isAligning = false,
                error = null
            )
        }
        loadSampleData()
    }

    fun loadSampleData() {
        val dataset = state.value.activeDataset
        val msg = "Loading ${dataset.label} sample display & metadata…"
        work(msg, "Could not load sample assets.") {
            val expectedBitmap = withContext(Dispatchers.IO) {
                when (dataset) {
                    ActiveDataset.ACG972 -> OfflineAnalysis.loadAcg972ExpectedBitmap(app)
                    ActiveDataset.ACH025 -> OfflineAnalysis.loadAch025ExpectedBitmap(app)
                    ActiveDataset.AEB905 -> OfflineAnalysis.loadAeb905ExpectedBitmap(app)
                    ActiveDataset.PG001 -> OfflineAnalysis.loadExpectedBitmap(app)
                }
            }
            val actualBitmap = withContext(Dispatchers.IO) {
                when (dataset) {
                    ActiveDataset.ACG972 -> OfflineAnalysis.loadAcg972ActualBitmap(app)
                    ActiveDataset.ACH025 -> OfflineAnalysis.loadAch025ActualBitmap(app)
                    ActiveDataset.AEB905 -> OfflineAnalysis.loadAeb905ActualBitmap(app)
                    ActiveDataset.PG001 -> OfflineAnalysis.loadActualBitmap(app)
                }
            }
            val catalog = withContext(Dispatchers.IO) {
                when (dataset) {
                    ActiveDataset.ACG972 -> OfflineAnalysis.loadAcg972Catalog(app)
                    ActiveDataset.ACH025 -> OfflineAnalysis.loadAch025Catalog(app)
                    ActiveDataset.AEB905 -> OfflineAnalysis.loadAeb905Catalog(app)
                    ActiveDataset.PG001 -> OfflineAnalysis.loadCatalog(app)
                }
            }
            mutableState.update {
                it.copy(
                    expected = expectedBitmap,
                    actual = actualBitmap,
                    catalog = catalog,
                    isSample = true,
                    alignmentReliable = true,
                    isAligning = false,
                    error = null
                )
            }
        }
    }

    fun restoreSamplePhoto() {
        val dataset = state.value.activeDataset
        work("Restoring sample actual photo…", "Could not restore sample photo.") {
            val actualBitmap = withContext(Dispatchers.IO) {
                when (dataset) {
                    ActiveDataset.ACG972 -> OfflineAnalysis.loadAcg972ActualBitmap(app)
                    ActiveDataset.ACH025 -> OfflineAnalysis.loadAch025ActualBitmap(app)
                    ActiveDataset.AEB905 -> OfflineAnalysis.loadAeb905ActualBitmap(app)
                    ActiveDataset.PG001 -> OfflineAnalysis.loadActualBitmap(app)
                }
            }
            mutableState.update {
                it.copy(
                    actual = actualBitmap,
                    isSample = true,
                    alignmentReliable = true,
                    isAligning = false,
                    error = null
                )
            }
        }
    }

    fun uploadActualPhoto(uri: Uri) {
        work("Loading replacement actual photo…", "Could not load actual photo.") {
            val bitmap = withContext(Dispatchers.IO) { decodeImage(app, uri, 3200) }
            mutableState.update { it.copy(actual = bitmap, isSample = false, error = null) }
        }
    }

    fun selectImage(uri: Uri, expected: Boolean) {
        work("Loading image…", "Could not read this image. Select a supported image file.") {
            val bitmap = withContext(Dispatchers.IO) { decodeImage(app, uri, 3200) }
            mutableState.update {
                if (expected) it.copy(expected = bitmap, isSample = false)
                else it.copy(actual = bitmap, isSample = false)
            }
        }
    }

    fun startAlignment() {
        if (state.value.busy == null && state.value.actual != null) {
            mutableState.update { it.copy(isAligning = true) }
        }
    }

    fun cancelAlignment() {
        mutableState.update { it.copy(isAligning = false) }
    }

    fun importCatalog(uri: Uri) {
        work("Loading SKU metadata…", "Invalid SKU metadata. Provide a JSON object with unique products and SKU names.") {
            val catalog = withContext(Dispatchers.IO) {
                val raw = app.contentResolver.openInputStream(uri)?.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var count = input.read(buffer)
                    while (count != -1) {
                        if (output.size() + count > 256_000) throw AnalysisFailure("SKU metadata must be under 256 KB.")
                        output.write(buffer, 0, count)
                        count = input.read(buffer)
                    }
                    output.toString(Charsets.UTF_8.name()).removePrefix("\uFEFF")
                } ?: throw IOException()
                parseCatalog(raw)
            }
            mutableState.update { it.copy(catalog = catalog, references = emptyMap(), isSample = false) }
        }
    }

    fun addSku(sku: String, name: String, visualNotes: String?) {
        val trimmedSku = sku.trim()
        val trimmedName = name.trim()
        if (trimmedSku.isBlank() || trimmedName.isBlank()) {
            error("SKU ID and product name are required.")
            return
        }
        val current = state.value.catalog
        if (current.any { it.id.equals(trimmedSku, ignoreCase = true) }) {
            error("SKU identifier '$trimmedSku' already exists.")
            return
        }
        val newSku = Sku(trimmedSku, trimmedName, visualNotes?.trim()?.ifEmpty { null })
        mutableState.update { it.copy(catalog = current + newSku, isSample = false, error = null) }
    }

    fun removeSku(skuId: String) {
        if (state.value.busy == null) {
            mutableState.update { it.copy(catalog = it.catalog.filterNot { item -> item.id == skuId }, references = it.references - skuId) }
        }
    }

    fun selectReference(sku: String, uri: Uri) {
        val current = state.value
        if (current.catalog.none { it.id == sku }) return
        if (sku !in current.references && current.references.size >= MAX_REFERENCES) {
            error("Attach up to $MAX_REFERENCES product reference photos.")
            return
        }
        work("Loading reference image…", "Could not read this reference photo.") {
            val reference = withContext(Dispatchers.IO) { decodeImage(app, uri, 768) }
            mutableState.update { it.copy(references = it.references + (sku to reference)) }
        }
    }

    fun removeReference(sku: String) {
        if (state.value.busy == null) mutableState.update { it.copy(references = it.references - sku) }
    }

    fun continueToCapture() {
        val current = state.value
        if (current.approvedReady && current.busy == null) {
            mutableState.update { it.copy(step = Step.CAPTURE, error = null) }
        }
    }

    fun back() {
        if (state.value.busy != null) return
        mutableState.update {
            when {
                it.isAligning -> it.copy(isAligning = false)
                it.step == Step.CAPTURE -> it.copy(step = Step.APPROVED, error = null)
                it.step == Step.RESULT -> it.copy(step = Step.CAPTURE, findings = emptyList(), error = null)
                else -> it
            }
        }
    }

    fun reset() {
        if (state.value.busy == null) {
            mutableState.value = ComplianceState()
            loadSampleData()
        }
    }

    fun capture(camera: LifecycleCameraController) {
        if (state.value.busy != null) return
        val file = try {
            File.createTempFile("display-", ".jpg", app.cacheDir)
        } catch (_: IOException) {
            error("Could not open private storage for the camera.")
            return
        }
        pendingPhoto = file
        mutableState.update { it.copy(busy = "Capturing display…", error = null) }
        try {
            camera.takePicture(
                ImageCapture.OutputFileOptions.Builder(file).build(),
                ContextCompat.getMainExecutor(app),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) = finishCapture(file, true)
                    override fun onError(exception: ImageCaptureException) = finishCapture(file, false)
                },
            )
        } catch (_: RuntimeException) {
            finishCapture(file, false)
        }
    }

    private fun finishCapture(file: File, saved: Boolean) {
        if (pendingPhoto != file) {
            file.delete()
            return
        }
        if (!saved) {
            pendingPhoto = null
            file.delete()
            mutableState.update { it.copy(busy = null, error = "Capture failed. Try again when the preview is ready.") }
            return
        }
        viewModelScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) { decodeImage(app, Uri.fromFile(file), 3200) }
                mutableState.update { it.copy(actual = bitmap, isSample = false, error = null) }
            } catch (ex: CancellationException) {
                throw ex
            } catch (_: Exception) {
                error("Could not open the captured photo. Try again.")
            } finally {
                pendingPhoto = null
                file.delete()
                mutableState.update { it.copy(busy = null) }
            }
        }
    }

    fun analyze(corners: List<org.opencv.core.Point>? = null) {
        val input = state.value
        val expected = input.expected ?: return
        val actual = input.actual ?: return
        if (input.catalog.isEmpty()) return

        if (input.selectedDisplayId != null) {
            work("Running DynamicCvAnalyzer for display ${input.selectedDisplayId}…", "Analysis failed. Try again.") {
                val database = com.planogram.compliance.data.room.AppDatabase.getDatabase(app)
                val repository = com.planogram.compliance.data.room.DisplayRepository(database.displayDao(), database.skuDao())
                val displayWithSkus = repository.getDisplayWithSkus(input.selectedDisplayId, input.selectedStore ?: "S507")

                if (displayWithSkus != null) {
                    val result = OfflineAnalysis.analyzeDynamic(app, displayWithSkus, expected, actual, input.catalog, corners) { status ->
                        mutableState.update { it.copy(busy = status) }
                    }

                    mutableState.update {
                        it.copy(
                            step = Step.RESULT,
                            isAligning = false,
                            findings = result.findings,
                            skuSummaries = result.skuFacingSummaries,
                            alignmentReliable = result.alignmentReliable,
                            compliancePercent = result.compliancePercent,
                            familyCompliancePercent = result.familyCompliancePercent,
                            extraFacings = result.extraFacings,
                            insufficientReason = result.reason
                        )
                    }
                }
            }
            return
        }

        val msg = when (input.activeDataset) {
            ActiveDataset.ACG972 -> "Running OpenCV SIFT & homography analysis for ACG972…"
            ActiveDataset.ACH025 -> "Running OpenCV SIFT feature matching & RANSAC verification…"
            ActiveDataset.AEB905 -> "Running OpenCV SIFT & homography analysis for AEB905…"
            ActiveDataset.PG001 -> "Running OpenCV template matching analysis…"
        }

        work(msg, "Analysis failed. Try again.") {
            val result = when (input.activeDataset) {
                ActiveDataset.ACG972 -> OfflineAnalysis.analyzeAcg972(
                    app, expected, actual, input.catalog, corners, input.isSample
                ) { status -> mutableState.update { it.copy(busy = status) } }
                ActiveDataset.ACH025 -> OfflineAnalysis.analyzeAch025(
                    app, expected, actual, input.catalog, corners, input.isSample
                ) { status -> mutableState.update { it.copy(busy = status) } }
                ActiveDataset.AEB905 -> OfflineAnalysis.analyzeAeb905(
                    app, expected, actual, input.catalog, corners, input.isSample
                ) { status -> mutableState.update { it.copy(busy = status) } }
                ActiveDataset.PG001 -> OfflineAnalysis.analyze(
                    app, expected, actual, input.catalog, corners
                ) { status -> mutableState.update { it.copy(busy = status) } }
            }

            if (result.needsAlignment) {
                mutableState.update {
                    it.copy(
                        step = Step.APPROVED,
                        isAligning = true,
                        busy = null,
                        error = result.reason ?: "Automatic boundary detection could not locate display. Please align the 4 corners manually."
                    )
                }
            } else {
                mutableState.update {
                    it.copy(
                        step = Step.RESULT,
                        isAligning = false,
                        findings = result.findings,
                        skuSummaries = result.skuFacingSummaries,
                        alignmentReliable = result.alignmentReliable,
                        compliancePercent = result.compliancePercent,
                        familyCompliancePercent = result.familyCompliancePercent,
                        extraFacings = result.extraFacings,
                        insufficientReason = result.reason
                    )
                }
            }
        }
    }

    private fun work(status: String, fallback: String, block: suspend () -> Unit) {
        if (state.value.busy != null) return
        mutableState.update { it.copy(busy = status, error = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: AnalysisFailure) {
                mutableState.update { it.copy(busy = null, error = ex.message ?: fallback, step = Step.APPROVED) }
            } catch (_: Exception) {
                mutableState.update { it.copy(busy = null, error = fallback, step = Step.APPROVED) }
            } finally {
                mutableState.update { it.copy(busy = null) }
            }
        }
    }

    override fun onCleared() {
        pendingPhoto?.delete()
        pendingPhoto = null
    }
}

private fun drawableToBitmap(context: Context, drawableId: Int, width: Int = 1280, height: Int = 576): Bitmap {
    val drawable = ContextCompat.getDrawable(context, drawableId) ?: throw IOException("Drawable not found")
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, width, height)
    drawable.draw(canvas)
    return bitmap
}

// The upload and preview use the same upright pixels. Model boxes need no further EXIF rotation.
private fun decodeImage(app: Application, uri: Uri, maxSide: Int): Bitmap {
    fun stream() = app.contentResolver.openInputStream(uri) ?: throw IOException()
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    stream().use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    val largest = maxOf(bounds.outWidth, bounds.outHeight)
    var sample = 1
    while (largest / sample / 2 >= maxSide) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = stream().use { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException()
    val exif = stream().use {
        try {
            ExifInterface(it)
        } catch (_: IOException) {
            null
        }
    }
    val matrix = Matrix().apply {
        if (exif?.isFlipped == true) setScale(-1f, 1f)
        postRotate(exif?.rotationDegrees?.toFloat() ?: 0f)
        val scale = minOf(1f, maxSide.toFloat() / maxOf(decoded.width, decoded.height))
        postScale(scale, scale)
    }
    val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    if (upright !== decoded) decoded.recycle()
    return upright
}
