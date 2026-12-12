package com.planogram.compliance.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.planogram.compliance.cv.Ach025CvAnalyzer
import com.planogram.compliance.cv.Pg001TemplateAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.opencv.core.Point

internal data class SkuFacingSummary(
    val sku: String,
    val name: String,
    val expectedFacings: Int,
    val observedFacings: Int
)

internal data class CvAnalysisResultData(
    val status: String,
    val alignmentReliable: Boolean,
    val needsAlignment: Boolean = false,
    val reason: String?,
    val expectedFacings: Int,
    val matches: Int,
    val mismatches: Int,
    val extraFacings: Int = 0,
    val uncertain: Int,
    val missing: Int,
    val compliancePercent: Double?,
    val familyCompliancePercent: Double? = null,
    val findings: List<Finding>,
    val skuFacingSummaries: List<SkuFacingSummary>
)

internal object OfflineAnalysis {

    fun loadAch025Catalog(context: Context): List<Sku> {
        return try {
            val raw = context.assets.open("ach025/sku_metadata.json").use { it.bufferedReader().readText() }
            val array = JSONArray(raw)
            val list = mutableListOf<Sku>()
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val articleNo = item.optLong("ArticleNo", -1L)
                val product = item.getString("Product")
                val upcCode = item.optLong("UpcCode", -1L)
                val available = item.optInt("Available", 0)
                val displayId = item.optString("DisplayID", "ACH025")

                val skuId = if (articleNo > 0) articleNo.toString() else "SKU-${i + 1}"
                val notes = "ArticleNo: $articleNo | UPC: $upcCode | Available: $available | DisplayID: $displayId"
                list.add(
                    Sku(
                        id = skuId,
                        name = product,
                        visualNotes = notes,
                        upcCode = if (upcCode > 0) upcCode.toString() else null,
                        articleNo = if (articleNo > 0) articleNo.toString() else null,
                        available = available == 1
                    )
                )
            }
            list
        } catch (ex: Exception) {
            Log.e("OfflineAnalysis", "Failed to load catalog from ach025/sku_metadata.json", ex)
            emptyList()
        }
    }

    fun loadAch025ExpectedBitmap(context: Context): Bitmap {
        return context.assets.open("ach025/expected_planogram.jpg").use { BitmapFactory.decodeStream(it) }
            ?: throw AnalysisFailure("Could not load ach025/expected_planogram.jpg from assets.")
    }

    fun loadAch025ActualBitmap(context: Context): Bitmap {
        return context.assets.open("ach025/actual_display.jpg").use { BitmapFactory.decodeStream(it) }
            ?: throw AnalysisFailure("Could not load ach025/actual_display.jpg from assets.")
    }

    suspend fun analyzeAch025(
        context: Context,
        expected: Bitmap,
        actual: Bitmap,
        catalog: List<Sku>,
        corners: List<Point>? = null,
        isSampleImage: Boolean = true,
        onProgress: (String) -> Unit
    ): CvAnalysisResultData = withContext(Dispatchers.Default) {
        onProgress("Initializing ACH025 OpenCV SIFT feature matcher…")
        val analyzer = Ach025CvAnalyzer(context)

        onProgress("Extracting SIFT descriptors, Lowe ratio matching & RANSAC verification…")
        val jsonResult = analyzer.analyze(actual, corners, isSampleImage)

        val expectedFacings = jsonResult.getInt("expected_facings")
        val matches = jsonResult.getInt("matches")
        val mismatches = jsonResult.getInt("mismatches")
        val extraFacings = jsonResult.optInt("extra_facings", 0)
        val uncertain = jsonResult.getInt("uncertain")
        val missing = 0
        val compliancePercent = if (jsonResult.isNull("exact_sku_compliance_percent")) null
        else jsonResult.getDouble("exact_sku_compliance_percent")
        val familyCompliancePercent = if (jsonResult.isNull("family_compliance_percent")) null
        else jsonResult.getDouble("family_compliance_percent")

        val findingsJson = jsonResult.getJSONArray("findings")
        val findings = mutableListOf<Finding>()

        for (i in 0 until findingsJson.length()) {
            val item = findingsJson.getJSONObject(i)
            val shelf = item.getInt("shelf")
            val position = item.getInt("position")
            val alignmentStr = item.optString("alignment", "PLANNED")
            val expectedFamily = if (item.isNull("expected_family")) null else item.getString("expected_family")
            val family = if (item.isNull("family")) null else item.getString("family")
            val candidate = if (item.isNull("candidate")) null else item.getString("candidate")
            val inliers = item.getInt("inliers")
            val verdictStr = item.getString("verdict")
            val explanation = item.getString("explanation")

            val alignmentEnum = if (alignmentStr == "EXTRA_FACING") Alignment.EXTRA else Alignment.PLANNED

            val expectedSlot = Slot(
                position = Position(shelf, position),
                alignment = alignmentEnum,
                presence = Presence.IDENTIFIED,
                sku = expectedFamily ?: "Unassigned Family",
                facings = 1,
                box = null,
                evidence = "Planned family: ${expectedFamily ?: "Unassigned"}"
            )

            val observedPresence = if (family != null) Presence.IDENTIFIED else Presence.UNKNOWN

            val observedSlot = Slot(
                position = Position(shelf, position),
                alignment = alignmentEnum,
                presence = observedPresence,
                sku = family ?: candidate,
                facings = 1,
                box = null,
                evidence = "$explanation (Inliers: $inliers)"
            )

            val verdict = when (verdictStr) {
                "FAMILY_MATCH_CANDIDATE" -> Verdict.MATCH
                "EXTRA_FACING" -> Verdict.EXTRA_FACING
                "FAMILY_MISMATCH_CANDIDATE" -> Verdict.MISMATCH
                else -> Verdict.UNCERTAIN
            }

            findings.add(Finding(expectedSlot, observedSlot, verdict, explanation))
        }

        val skuSummaries = catalog.map { sku ->
            SkuFacingSummary(sku.id, sku.name, expectedFacings = 0, observedFacings = 0)
        }

        CvAnalysisResultData(
            status = "ANALYZED",
            alignmentReliable = true,
            needsAlignment = false,
            reason = "ACH025 family recognition completed. Exact article SKU identity unresolved.",
            expectedFacings = expectedFacings,
            matches = matches,
            mismatches = mismatches,
            extraFacings = extraFacings,
            uncertain = uncertain,
            missing = missing,
            compliancePercent = compliancePercent,
            familyCompliancePercent = familyCompliancePercent,
            findings = findings,
            skuFacingSummaries = skuSummaries
        )
    }

    fun loadCatalog(context: Context): List<Sku> {
        return try {
            val raw = context.assets.open("pg001/PG001.json").use { it.bufferedReader().readText() }
            val array = JSONArray(raw)
            val list = mutableListOf<Sku>()
            val seen = mutableSetOf<String>()
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val sku = item.getString("SKU_ID")
                if (seen.add(sku)) {
                    val name = item.getString("ProductName")
                    val shelf = item.getInt("ShelfNumber")
                    val pos = item.getInt("ProductPosition")
                    val facings = item.getInt("ExpectedFacings")
                    val notes = "Shelf $shelf, Position $pos, Expected Facings: $facings"
                    list.add(Sku(sku, name, notes))
                }
            }
            list
        } catch (ex: Exception) {
            Log.e("OfflineAnalysis", "Failed to load catalog from pg001/PG001.json", ex)
            emptyList()
        }
    }

    fun loadExpectedBitmap(context: Context): Bitmap {
        return context.assets.open("pg001/expected_planogram.jpeg").use { BitmapFactory.decodeStream(it) }
            ?: throw AnalysisFailure("Could not load expected_planogram.jpeg from assets.")
    }

    fun loadActualBitmap(context: Context): Bitmap {
        return context.assets.open("pg001/actual_display.jpeg").use { BitmapFactory.decodeStream(it) }
            ?: throw AnalysisFailure("Could not load actual_display.jpeg from assets.")
    }

    suspend fun analyze(
        context: Context,
        expected: Bitmap,
        actual: Bitmap,
        catalog: List<Sku>,
        corners: List<Point>? = null,
        onProgress: (String) -> Unit
    ): CvAnalysisResultData = withContext(Dispatchers.Default) {
        onProgress("Initializing OpenCV template matching…")
        val analyzer = Pg001TemplateAnalyzer(context)

        onProgress("Running OpenCV template matching & frame anchor verification…")
        val jsonResult = analyzer.analyze(actual, corners)

        val status = jsonResult.getString("status")
        val alignmentReliable = status == "ANALYZED"
        val needsAlignment = status == "NEEDS_ALIGNMENT"
        val reason = if (jsonResult.has("reason") && !jsonResult.isNull("reason")) jsonResult.getString("reason") else null

        if (needsAlignment) {
            return@withContext CvAnalysisResultData(
                status = status,
                alignmentReliable = false,
                needsAlignment = true,
                reason = reason ?: "Automatic boundary detection returned null. Manual alignment required.",
                expectedFacings = 0,
                matches = 0,
                mismatches = 0,
                uncertain = 0,
                missing = 0,
                compliancePercent = null,
                findings = emptyList(),
                skuFacingSummaries = emptyList()
            )
        }

        val expectedFacings = jsonResult.getInt("expected_facings")
        val matches = jsonResult.getInt("matches")
        val mismatches = jsonResult.getInt("mismatches")
        val uncertain = jsonResult.getInt("uncertain")
        val missing = jsonResult.getInt("missing")
        val compliancePercent = if (jsonResult.isNull("confirmed_compliance_percent")) null else jsonResult.getDouble("confirmed_compliance_percent")

        val findingsJson = jsonResult.getJSONArray("findings")
        val findings = mutableListOf<Finding>()

        for (i in 0 until findingsJson.length()) {
            val item = findingsJson.getJSONObject(i)
            val shelf = item.getInt("shelf")
            val position = item.getInt("position")
            val expectedSku = item.getString("expected_sku")
            val expectedName = item.getString("expected_name")
            val observedSku = if (item.isNull("observed_sku")) null else item.getString("observed_sku")
            val observation = item.getString("observation")
            val verdictStr = item.getString("verdict")
            val itemReason = item.getString("reason")

            val expectedSlot = Slot(
                position = Position(shelf, position),
                alignment = Alignment.PLANNED,
                presence = Presence.IDENTIFIED,
                sku = expectedSku,
                facings = 1,
                box = null,
                evidence = "Expected $expectedName ($expectedSku)"
            )

            val observedPresence = when (observation) {
                "PRODUCT" -> Presence.IDENTIFIED
                "EMPTY" -> Presence.EMPTY
                else -> Presence.UNKNOWN
            }

            val observedSlot = Slot(
                position = Position(shelf, position),
                alignment = Alignment.PLANNED,
                presence = observedPresence,
                sku = observedSku,
                facings = if (observedPresence == Presence.EMPTY) 0 else 1,
                box = null,
                evidence = itemReason
            )

            val verdict = when (verdictStr) {
                "MATCH" -> Verdict.MATCH
                "MISMATCH" -> Verdict.MISMATCH
                else -> Verdict.UNCERTAIN
            }

            findings.add(Finding(expectedSlot, observedSlot, verdict, itemReason))
        }

        // Calculate SKU-level facing summaries dynamically from catalog and findings
        val skuSummaries = catalog.map { sku ->
            val exp = findings.count { it.expected?.sku == sku.id }
            val obs = findings.count { it.observed?.sku == sku.id }
            SkuFacingSummary(sku.id, sku.name, exp, obs)
        }

        CvAnalysisResultData(
            status = status,
            alignmentReliable = alignmentReliable,
            needsAlignment = false,
            reason = reason,
            expectedFacings = expectedFacings,
            matches = matches,
            mismatches = mismatches,
            extraFacings = 0,
            uncertain = uncertain,
            missing = missing,
            compliancePercent = compliancePercent,
            familyCompliancePercent = compliancePercent,
            findings = findings,
            skuFacingSummaries = skuSummaries
        )
    }
}
