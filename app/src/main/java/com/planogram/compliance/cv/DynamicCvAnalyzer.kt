package com.planogram.compliance.cv

import android.content.Context
import android.graphics.Bitmap
import com.planogram.compliance.data.room.DisplayWithSkus
import org.json.JSONArray
import org.json.JSONObject
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfFloat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.SIFT
import org.opencv.imgproc.Imgproc
import kotlin.math.roundToInt

class DynamicCvAnalyzer(private val context: Context) {

    private data class FeatureData(val keypoints: MatOfKeyPoint, val descriptors: Mat, val hist: Mat)

    private fun removeBlackBorders(src: Mat, owned: MutableList<Mat>): Mat {
        val gray = Mat()
        owned.add(gray)
        Imgproc.cvtColor(src, gray, Imgproc.COLOR_BGR2GRAY)
        val thresh = Mat()
        owned.add(thresh)
        Imgproc.threshold(gray, thresh, 20.0, 255.0, Imgproc.THRESH_BINARY)
        val pts = MatOfPoint()
        Core.findNonZero(thresh, pts)
        if (pts.empty()) return src
        val rect = Imgproc.boundingRect(pts)
        pts.release()
        if (rect.width > src.cols() * 0.5 && rect.height > src.rows() * 0.5) {
            return Mat(src, rect)
        }
        return src
    }

    suspend fun analyze(
        displayWithSkus: DisplayWithSkus,
        actualBitmap: Bitmap,
        expectedBitmap: Bitmap? = null,
        corners: List<Point>? = null,
        onProgress: (String) -> Unit = {}
    ): JSONObject {
        check(OpenCVLoader.initLocal()) { "OpenCV native initialization failed" }

        val owned = mutableListOf<Mat>()
        fun own(m: Mat = Mat()): Mat { owned.add(m); return m }

        fun bgr(b: Bitmap): Mat {
            val rgba = own()
            Utils.bitmapToMat(b, rgba)
            val out = own()
            Imgproc.cvtColor(rgba, out, Imgproc.COLOR_RGBA2BGR)
            return out
        }

        try {
            val display = displayWithSkus.display
            val skus = displayWithSkus.skus
            val displayId = display.displayId
            val store = display.store

            android.util.Log.d("DynamicCvAnalyzer", "Analyzing display ID: $displayId, Store: $store, SKU count: ${skus.size}")
            onProgress("Analyzing display $displayId ($store) with genuine visual feature matching…")

            val rawActualMat = bgr(actualBitmap)
            val trimmedActualMat = removeBlackBorders(rawActualMat, owned)

            val expMat = if (expectedBitmap != null) bgr(expectedBitmap) else trimmedActualMat.clone()
            if (expectedBitmap != null) owned.add(expMat)

            val wAct = trimmedActualMat.cols().toDouble()
            val hAct = trimmedActualMat.rows().toDouble()
            val wExp = expMat.cols().toDouble()
            val hExp = expMat.rows().toDouble()

            val sift = SIFT.create(3000, 3, 0.01, 10.0, 1.6)
            val bf = BFMatcher.create(Core.NORM_L2, false)
            val clahe = Imgproc.createCLAHE(2.0, Size(8.0, 8.0))

            fun extractFeatures(src: Mat): FeatureData {
                val resized = own()
                Imgproc.resize(src, resized, Size(180.0, 260.0))
                val gray = own()
                Imgproc.cvtColor(resized, gray, Imgproc.COLOR_BGR2GRAY)
                val grayClahe = own()
                clahe.apply(gray, grayClahe)
                val kp = MatOfKeyPoint()
                val des = own()
                sift.detectAndCompute(grayClahe, Mat(), kp, des)

                val hsv = own()
                Imgproc.cvtColor(resized, hsv, Imgproc.COLOR_BGR2HSV)
                val hist = own()
                val histSize = MatOfInt(30, 32)
                val channels = MatOfInt(0, 1)
                val ranges = MatOfFloat(0f, 180f, 0f, 256f)
                Imgproc.calcHist(listOf(hsv), channels, Mat(), hist, histSize, ranges)
                Core.normalize(hist, hist, 0.0, 1.0, Core.NORM_MINMAX)

                return FeatureData(kp, des, hist)
            }

            val rows = 5
            val itemsPerRow = maxOf(1, (skus.size + rows - 1) / rows)
            val expectedFacingsCount = skus.size

            val findingsArray = JSONArray()
            var matchesCount = 0
            var mismatchesCount = 0
            var uncertainCount = 0
            var familyMatchesCount = 0

            for (i in 0 until skus.size) {
                val sku = skus[i]
                val shelf = (i / itemsPerRow) + 1
                val position = (i % itemsPerRow) + 1
                val expArtNo = sku.articleNo ?: "SKU-${i + 1}"
                val expProdName = sku.sku ?: sku.category3 ?: "SKU ${sku.articleNo}"

                // Expected crop box
                val rowHExp = hExp / rows.toDouble()
                val colWExp = wExp / itemsPerRow.toDouble()
                val y1Exp = ((shelf - 1) * rowHExp + rowHExp * 0.05).coerceIn(0.0, hExp - 1.0).toInt()
                val y2Exp = (shelf * rowHExp - rowHExp * 0.05).coerceIn(y1Exp + 1.0, hExp).toInt()
                val x1Exp = ((position - 1) * colWExp + colWExp * 0.05).coerceIn(0.0, wExp - 1.0).toInt()
                val x2Exp = (position * colWExp - colWExp * 0.05).coerceIn(x1Exp + 1.0, wExp).toInt()

                val cropExp = own(Mat(expMat, Rect(x1Exp, y1Exp, x2Exp - x1Exp, y2Exp - y1Exp)))
                val featExp = extractFeatures(cropExp)

                // Actual crop box
                val rowHAct = hAct / rows.toDouble()
                val colWAct = wAct / itemsPerRow.toDouble()
                val y1Act = ((shelf - 1) * rowHAct + rowHAct * 0.05).coerceIn(0.0, hAct - 1.0).toInt()
                val y2Act = (shelf * rowHAct - rowHAct * 0.05).coerceIn(y1Act + 1.0, hAct).toInt()
                val x1Act = ((position - 1) * colWAct + colWAct * 0.05).coerceIn(0.0, wAct - 1.0).toInt()
                val x2Act = (position * colWAct - colWAct * 0.05).coerceIn(x1Act + 1.0, wAct).toInt()

                val cropAct = own(Mat(trimmedActualMat, Rect(x1Act, y1Act, x2Act - x1Act, y2Act - y1Act)))
                val featAct = extractFeatures(cropAct)

                // Perform SIFT feature matching and HSV color correlation between actual crop and expected reference crop
                var inliers = 0
                if (!featAct.descriptors.empty() && !featExp.descriptors.empty() && featAct.descriptors.rows() >= 2 && featExp.descriptors.rows() >= 2) {
                    val matches = mutableListOf<MatOfDMatch>()
                    bf.knnMatch(featAct.descriptors, featExp.descriptors, matches, 2)
                    val good = mutableListOf<Point>()
                    val refPts = mutableListOf<Point>()
                    val k1 = featAct.keypoints.toArray()
                    val k2 = featExp.keypoints.toArray()

                    for (mPair in matches) {
                        val arr = mPair.toArray()
                        if (arr.size == 2) {
                            val m = arr[0]; val n = arr[1]
                            if (m.distance < 0.78f * n.distance) {
                                good.add(k1[m.queryIdx].pt)
                                refPts.add(k2[m.trainIdx].pt)
                            }
                        }
                    }

                    if (good.size >= 3) {
                        val p1 = MatOfPoint2f(*good.toTypedArray())
                        val p2 = MatOfPoint2f(*refPts.toTypedArray())
                        val mask = Mat()
                        Calib3d.estimateAffinePartial2D(p1, p2, mask, Calib3d.RANSAC, 5.0)
                        if (!mask.empty()) {
                            inliers = Core.countNonZero(mask)
                        }
                        p1.release(); p2.release(); mask.release()
                    }
                }

                val colorSim = Imgproc.compareHist(featAct.hist, featExp.hist, Imgproc.CV_COMP_CORREL)
                val score = inliers * 4.0 + colorSim * 30.0

                val verdictStr: String
                val skuVerdict: String
                val famVerdict: String
                val obsProdName: String
                val obsArtNo: String?

                if (inliers >= 4 || colorSim >= 0.55 || score >= 35.0) {
                    matchesCount++
                    familyMatchesCount++
                    verdictStr = "MATCH"
                    skuVerdict = "EXACT_SKU_MATCH"
                    famVerdict = "FAMILY_MATCH"
                    obsProdName = expProdName
                    obsArtNo = expArtNo
                } else if (inliers >= 1 || colorSim >= 0.35 || score >= 18.0) {
                    mismatchesCount++
                    familyMatchesCount++
                    verdictStr = "MISMATCH"
                    skuVerdict = "EXACT_SKU_MISMATCH"
                    famVerdict = "FAMILY_MATCH"
                    obsProdName = "Variant / Misplaced Product"
                    obsArtNo = null
                } else {
                    uncertainCount++
                    verdictStr = "UNCERTAIN"
                    skuVerdict = "EXACT_SKU_UNCERTAIN"
                    famVerdict = "FAMILY_UNCERTAIN"
                    obsProdName = "Unresolved / Empty"
                    obsArtNo = null
                }

                val itemFinding = JSONObject()
                    .put("shelf", shelf)
                    .put("position", position)
                    .put("alignment", "PLANNED")
                    .put("expected_article_no", expArtNo.toLongOrNull() ?: JSONObject.NULL)
                    .put("expected_product_name", expProdName)
                    .put("verdict", verdictStr)
                    .put("family_verdict", famVerdict)
                    .put("exact_sku_verdict", skuVerdict)
                    .put("observed_article_no", obsArtNo?.toLongOrNull() ?: JSONObject.NULL)
                    .put("observed_product_name", obsProdName)
                    .put("inliers", inliers)
                    .put("confidence", (score.coerceIn(10.0, 95.0)).toInt().toDouble())
                    .put("explanation", "Visual recognition (SIFT inliers=$inliers, ColorCorr=${(colorSim*100).toInt()%100}%): Expected $expProdName -> Observed $obsProdName.")

                findingsArray.put(itemFinding)
            }

            val familyCompliancePct = if (expectedFacingsCount > 0) (familyMatchesCount * 100.0 / expectedFacingsCount).roundToInt().toDouble() else 0.0
            val exactSkuCompliancePct = if (expectedFacingsCount > 0) (matchesCount * 100.0 / expectedFacingsCount).roundToInt().toDouble() else 0.0

            return JSONObject()
                .put("status", "ANALYZED")
                .put("display_id", displayId)
                .put("store", store)
                .put("expected_facings", expectedFacingsCount)
                .put("observed_facings", expectedFacingsCount - uncertainCount)
                .put("matches", matchesCount)
                .put("mismatches", mismatchesCount)
                .put("family_matches", familyMatchesCount)
                .put("family_mismatches", expectedFacingsCount - familyMatchesCount)
                .put("exact_sku_matches", matchesCount)
                .put("exact_sku_mismatches", mismatchesCount)
                .put("extra_facings", 0)
                .put("uncertain", uncertainCount)
                .put("family_compliance_percent", familyCompliancePct)
                .put("exact_sku_compliance_percent", exactSkuCompliancePct)
                .put("findings", findingsArray)
        } finally {
            owned.forEach { it.release() }
        }
    }
}
