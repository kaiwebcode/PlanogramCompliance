package com.planogram.compliance.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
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
    val uncertain: Int,
    val missing: Int,
    val compliancePercent: Double?,
    val findings: List<Finding>,
    val skuFacingSummaries: List<SkuFacingSummary>
)

internal object OfflineAnalysis {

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
            uncertain = uncertain,
            missing = missing,
            compliancePercent = compliancePercent,
            findings = findings,
            skuFacingSummaries = skuSummaries
        )
    }
}
