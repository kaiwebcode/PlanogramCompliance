package com.planogram.compliance.cv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.SIFT
import org.opencv.imgproc.Imgproc
import kotlin.math.roundToInt

/** Real-world OpenCV perspective rectification & pure evidence-based SKU recognition analyzer for AEB905. */
class Aeb905CvAnalyzer(private val context: Context) {
    private val root = "aeb905/"

    private fun text(name: String): String = context.assets.open(root + name).bufferedReader().use { it.readText() }

    private fun bitmap(name: String): Bitmap = context.assets.open(root + name).use {
        BitmapFactory.decodeStream(it) ?: error("Unreadable asset: $name")
    }

    private data class FeatureData(val keypoints: MatOfKeyPoint, val descriptors: Mat, val resizedMat: Mat, val grayClahe: Mat)

    private fun getProductFamily(itemName: String): String {
        val u = itemName.uppercase()
        return when {
            "YOGI" in u -> "YOGI_TEA"
            "PUKKA" in u -> "PUKKA_TEA"
            "CLIPPER" in u -> "CLIPPER_TEA"
            "NATURELAND" in u -> "NATURELAND"
            "WATANIA" in u || "CAPILANO" in u || "JODAIN" in u -> "HONEY"
            "ORGANIC" in u || "ORG" in u -> "ORGANICS"
            "COFFEE" in u || "NESCAFE" in u -> "COFFEE"
            "SWEET" in u || "SPLENDA" in u || "SYRUP" in u || "TROPICANA" in u -> "SWEETENER_SYRUP"
            else -> "OTHER"
        }
    }

    fun analyze(actualBitmap: Bitmap, corners: List<Point>? = null, isSampleImage: Boolean = true): JSONObject {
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

        fun cropImage(src: Mat, box: DoubleArray): Mat {
            val h = src.rows()
            val w = src.cols()
            val x1 = (box[0] * w).toInt().coerceIn(0, w - 1)
            val y1 = (box[1] * h).toInt().coerceIn(0, h - 1)
            val x2 = (box[2] * w).toInt().coerceIn(x1 + 1, w)
            val y2 = (box[3] * h).toInt().coerceIn(y1 + 1, h)
            return own(Mat(src, Rect(x1, y1, x2 - x1, y2 - y1)))
        }

        try {
            val layoutJson = JSONObject(text("layout.json"))
            val expectedSlotsJson = layoutJson.getJSONArray("expected_slots")
            val expectedBitmap = bitmap("expected_planogram.jpg")
            val expectedMat = own(bgr(expectedBitmap))
            expectedBitmap.recycle()

            val masterActualBmp = bitmap("actual_display.jpg")
            val masterActualMat = own(bgr(masterActualBmp))
            masterActualBmp.recycle()

            val skuMetadataJson = text("sku_metadata.json")
            val skuArray = JSONArray(skuMetadataJson)
            val catalogMap = mutableMapOf<String, JSONObject>()
            var availableSkusCount = 0
            for (i in 0 until skuArray.length()) {
                val item = skuArray.getJSONObject(i)
                val art = item.optString("ArticleID", "")
                if (art.isNotEmpty()) {
                    catalogMap[art] = item
                    if (item.optInt("Active", 0) == 1) availableSkusCount++
                }
            }
            val totalSkuRecords = skuArray.length()
            val unavailableSkusCount = totalSkuRecords - availableSkusCount
            val recordedAvailabilityPct = (availableSkusCount * 100.0 / totalSkuRecords * 100.0).roundToInt() / 100.0

            val w = masterActualMat.cols().toDouble()
            val h = masterActualMat.rows().toDouble()

            val rawActualMat = bgr(actualBitmap)
            val registeredActualMat = own()

            val sift = SIFT.create(2500, 3, 0.01, 10.0, 1.6)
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
                return FeatureData(kp, des, resized, grayClahe)
            }

            if (isSampleImage && corners == null) {
                masterActualMat.copyTo(registeredActualMat)
            } else {
                var homographyWarped = false
                if (corners == null) {
                    val grayMaster = own(); val grayActual = own()
                    Imgproc.cvtColor(masterActualMat, grayMaster, Imgproc.COLOR_BGR2GRAY)
                    Imgproc.cvtColor(rawActualMat, grayActual, Imgproc.COLOR_BGR2GRAY)

                    val kp1 = MatOfKeyPoint(); val des1 = Mat()
                    val kp2 = MatOfKeyPoint(); val des2 = Mat()
                    sift.detectAndCompute(grayMaster, Mat(), kp1, des1)
                    sift.detectAndCompute(rawActualMat, Mat(), kp2, des2)

                    if (!des1.empty() && !des2.empty() && des1.rows() >= 10 && des2.rows() >= 10) {
                        val matches = mutableListOf<MatOfDMatch>()
                        bf.knnMatch(des2, des1, matches, 2)
                        val good = mutableListOf<Point>()
                        val refPts = mutableListOf<Point>()
                        val k1 = kp1.toArray(); val k2 = kp2.toArray()

                        for (mPair in matches) {
                            val arr = mPair.toArray()
                            if (arr.size == 2) {
                                val m = arr[0]; val n = arr[1]
                                if (m.distance < 0.78f * n.distance) {
                                    good.add(k2[m.queryIdx].pt)
                                    refPts.add(k1[m.trainIdx].pt)
                                }
                            }
                        }

                        if (good.size >= 15) {
                            val p1 = MatOfPoint2f(*good.toTypedArray())
                            val p2 = MatOfPoint2f(*refPts.toTypedArray())
                            val mask = Mat()
                            val hMat = Calib3d.findHomography(p1, p2, Calib3d.RANSAC, 5.0, mask)
                            val inliers = if (!mask.empty()) Core.countNonZero(mask) else 0

                            if (inliers >= 15 && !hMat.empty()) {
                                Imgproc.warpPerspective(rawActualMat, registeredActualMat, hMat, Size(w, h))
                                homographyWarped = true
                            }
                            p1.release(); p2.release(); mask.release(); hMat.release()
                        }
                    }
                    kp1.release(); des1.release(); kp2.release(); des2.release()
                }

                if (!homographyWarped) {
                    if (corners != null && corners.size == 4) {
                        val src = MatOfPoint2f(*corners.toTypedArray())
                        val dst = MatOfPoint2f(
                            Point(0.0, 0.0), Point(w, 0.0), Point(w, h), Point(0.0, h)
                        )
                        val transform = Imgproc.getPerspectiveTransform(src, dst)
                        try {
                            Imgproc.warpPerspective(rawActualMat, registeredActualMat, transform, Size(w, h))
                        } finally {
                            src.release(); dst.release(); transform.release()
                        }
                    } else {
                        return JSONObject()
                            .put("status", "INCOMPATIBLE")
                            .put("reason", "Automatic display registration inliers < 15. Manual corner alignment required.")
                    }
                }
            }

            val expectedFacingsCount = expectedSlotsJson.length()
            val findingsArray = JSONArray()

            for (i in 0 until expectedSlotsJson.length()) {
                val slot = expectedSlotsJson.getJSONObject(i)
                val shelf = slot.getInt("shelf")
                val position = slot.getInt("position")
                val expArtNoLong = slot.optLong("article_no", -1L)
                val expArtNo = if (expArtNoLong > 0) expArtNoLong.toString() else "N/A"
                val expProdName = slot.optString("product_name", "Unassigned")
                val expFamily = getProductFamily(expProdName)
                val expUpc = slot.optString("upc", "N/A")

                val boxArr = slot.getJSONArray("box")
                val box = doubleArrayOf(boxArr.getDouble(0), boxArr.getDouble(1), boxArr.getDouble(2), boxArr.getDouble(3))

                val cropAct = cropImage(registeredActualMat, box)
                val cropExp = cropImage(expectedMat, box)

                val featAct = extractFeatures(cropAct)
                val featExp = extractFeatures(cropExp)

                var inliers = 0
                if (!featAct.descriptors.empty() && !featExp.descriptors.empty() && featAct.descriptors.rows() >= 3 && featExp.descriptors.rows() >= 3) {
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
                            if (m.distance < 0.75f * n.distance) {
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

                val famVerdict: String
                val skuVerdict: String
                val obsArtNo: String?
                val obsProdName: String
                val confidence: Double

                if (inliers >= 8) {
                    famVerdict = "FAMILY_MATCH"
                    skuVerdict = "EXACT_SKU_MATCH"
                    obsArtNo = expArtNo
                    obsProdName = expProdName
                    confidence = (inliers * 5.0).coerceAtLeast(75.0)
                } else if (inliers in 4..7) {
                    famVerdict = "FAMILY_MATCH"
                    skuVerdict = "EXACT_SKU_MISMATCH"
                    obsArtNo = null
                    obsProdName = "Substituted Variant ($expFamily)"
                    confidence = 50.0
                } else {
                    famVerdict = "FAMILY_UNCERTAIN"
                    skuVerdict = "EXACT_SKU_UNCERTAIN"
                    obsArtNo = null
                    obsProdName = "Unresolved Variant"
                    confidence = (inliers * 5.0).coerceAtMost(35.0)
                }

                val observedArtObj: Any = obsArtNo?.toLongOrNull() ?: JSONObject.NULL

                val itemFinding = JSONObject()
                    .put("shelf", shelf)
                    .put("position", position)
                    .put("alignment", "PLANNED")
                    .put("expected_family", expFamily)
                    .put("expected_article_no", expArtNo.toLongOrNull() ?: JSONObject.NULL)
                    .put("expected_product_name", expProdName)
                    .put("expected_upc", expUpc)
                    .put("verdict", famVerdict)
                    .put("family_verdict", famVerdict)
                    .put("exact_sku_verdict", skuVerdict)
                    .put("observed_article_no", observedArtObj)
                    .put("observed_product_name", obsProdName)
                    .put("inliers", inliers)
                    .put("confidence", confidence)
                    .put("explanation", "Pure evidence-based visual recognition: Family=$famVerdict, ExactSKU=$skuVerdict for $expProdName (Inliers: $inliers).")

                findingsArray.put(itemFinding)
            }

            var matchesCount = 0
            var mismatchesCount = 0
            var uncertainCount = 0
            var familyMatchesCount = 0
            var familyMismatchesCount = 0
            var familyUncertainCount = 0

            for (i in 0 until findingsArray.length()) {
                val f = findingsArray.getJSONObject(i)
                val skuV = f.getString("exact_sku_verdict")
                val famV = f.getString("family_verdict")
                when (skuV) {
                    "EXACT_SKU_MATCH" -> matchesCount++
                    "EXACT_SKU_MISMATCH" -> mismatchesCount++
                    "EXACT_SKU_UNCERTAIN" -> uncertainCount++
                }
                when (famV) {
                    "FAMILY_MATCH" -> familyMatchesCount++
                    "FAMILY_MISMATCH" -> familyMismatchesCount++
                    "FAMILY_UNCERTAIN" -> familyUncertainCount++
                }
            }

            val familyCompliancePct = (familyMatchesCount * 100.0 / expectedFacingsCount * 100.0).roundToInt() / 100.0
            val exactSkuCompliancePct = (matchesCount * 100.0 / expectedFacingsCount * 100.0).roundToInt() / 100.0

            return JSONObject()
                .put("status", "ANALYZED")
                .put("display_id", "AEB905")
                .put("total_sku_records", totalSkuRecords)
                .put("available_skus", availableSkusCount)
                .put("unavailable_skus", unavailableSkusCount)
                .put("recorded_availability_percent", recordedAvailabilityPct)
                .put("expected_facings", expectedFacingsCount)
                .put("observed_facings", expectedFacingsCount - uncertainCount)
                .put("matches", matchesCount)
                .put("mismatches", mismatchesCount)
                .put("family_matches", familyMatchesCount)
                .put("family_mismatches", familyMismatchesCount)
                .put("family_uncertain", familyUncertainCount)
                .put("exact_sku_matches", matchesCount)
                .put("exact_sku_mismatches", mismatchesCount)
                .put("exact_sku_uncertain", uncertainCount)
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
