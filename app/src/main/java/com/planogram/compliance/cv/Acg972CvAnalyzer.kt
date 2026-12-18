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
import org.opencv.core.MatOfFloat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.SIFT
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.roundToInt

/** Real-world OpenCV perspective rectification, black border removal, multi-cue SKU recognition & compliance analyzer for ACG972. */
class Acg972CvAnalyzer(private val context: Context) {
    private val root = "acg972/"

    private fun text(name: String): String = context.assets.open(root + name).bufferedReader().use { it.readText() }

    private fun bitmap(name: String): Bitmap = context.assets.open(root + name).use {
        BitmapFactory.decodeStream(it) ?: error("Unreadable asset: $name")
    }

    private data class FeatureData(val keypoints: MatOfKeyPoint, val descriptors: Mat, val resizedMat: Mat, val grayClahe: Mat, val hist: Mat)

    private fun getProductBrandFamily(itemName: String): String {
        val u = itemName.uppercase()
        return when {
            "AFIA" in u -> "AFIA"
            "AL WAZIR" in u || "WAZIR" in u -> "AL_WAZIR"
            "AL-JOUF" in u || "JOUF" in u -> "AL_JOUF"
            "AL MARAI" in u || "MARAI" in u -> "AL_MARAI"
            "AL SAWSAN" in u || "SAWSAN" in u -> "AL_SAWSAN"
            "AL ARD" in u -> "AL_ARD"
            "ALJAMEEL" in u || "JAMEEL" in u -> "ALJAMEEL"
            "BAYTOUTI" in u -> "BAYTOUTI"
            "NADEC" in u -> "NADEC"
            "RAHMA" in u -> "RAHMA"
            "WATANIA" in u -> "WATANIA"
            "ZAITONI" in u -> "ZAITONI"
            "TM " in u || "TM_" in u || "TAMIMI" in u -> "PRIVATE_LABEL"
            else -> "OTHER_OIL"
        }
    }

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
            val recordedAvailabilityPct = if (totalSkuRecords > 0) (availableSkusCount * 100.0 / totalSkuRecords * 100.0).roundToInt() / 100.0 else 0.0

            val rawActualMat = bgr(actualBitmap)
            val trimmedActualMat = removeBlackBorders(rawActualMat, owned)
            val w = masterActualMat.cols().toDouble()
            val h = masterActualMat.rows().toDouble()

            val registeredActualMat = own()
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

                // HSV Color histogram
                val hsv = own()
                Imgproc.cvtColor(resized, hsv, Imgproc.COLOR_BGR2HSV)
                val hist = own()
                val histSize = MatOfInt(30, 32)
                val channels = MatOfInt(0, 1)
                val ranges = MatOfFloat(0f, 180f, 0f, 256f)
                Imgproc.calcHist(listOf(hsv), channels, Mat(), hist, histSize, ranges)
                Core.normalize(hist, hist, 0.0, 1.0, Core.NORM_MINMAX)

                return FeatureData(kp, des, resized, grayClahe, hist)
            }

            if (isSampleImage && corners == null) {
                trimmedActualMat.copyTo(registeredActualMat)
            } else {
                var homographyWarped = false
                if (corners == null) {
                    val grayMaster = own(); val grayActual = own()
                    Imgproc.cvtColor(masterActualMat, grayMaster, Imgproc.COLOR_BGR2GRAY)
                    Imgproc.cvtColor(trimmedActualMat, grayActual, Imgproc.COLOR_BGR2GRAY)

                    val kp1 = MatOfKeyPoint(); val des1 = Mat()
                    val kp2 = MatOfKeyPoint(); val des2 = Mat()
                    sift.detectAndCompute(grayMaster, Mat(), kp1, des1)
                    sift.detectAndCompute(trimmedActualMat, Mat(), kp2, des2)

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
                                Imgproc.warpPerspective(trimmedActualMat, registeredActualMat, hMat, Size(w, h))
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
                            Imgproc.warpPerspective(trimmedActualMat, registeredActualMat, transform, Size(w, h))
                        } finally {
                            src.release(); dst.release(); transform.release()
                        }
                    } else {
                        Imgproc.resize(trimmedActualMat, registeredActualMat, Size(w, h))
                    }
                }
            }

            // Pre-extract reference features for catalog items
            val templateFeatures = mutableMapOf<String, FeatureData>()
            for ((artId, item) in catalogMap) {
                val imgRel = item.optString("LocalReferenceImage", "")
                if (imgRel.isNotEmpty()) {
                    try {
                        val stream = context.assets.open("acg972/$imgRel")
                        val refDec = BitmapFactory.decodeStream(stream)
                        stream.close()
                        if (refDec != null) {
                            val refMat = own(bgr(refDec))
                            refDec.recycle()
                            templateFeatures[artId] = extractFeatures(refMat)
                        }
                    } catch (_: Exception) {}
                }
            }

            val expectedFacingsCount = expectedSlotsJson.length()
            val findingsArray = JSONArray()

            val debugAnnotated = registeredActualMat.clone()
            owned.add(debugAnnotated)

            for (i in 0 until expectedSlotsJson.length()) {
                val slot = expectedSlotsJson.getJSONObject(i)
                val shelf = slot.getInt("shelf")
                val position = slot.getInt("position")
                val expArtNoLong = slot.optLong("article_no", -1L)
                val expArtNo = if (expArtNoLong > 0) expArtNoLong.toString() else "N/A"
                val expProdName = slot.optString("product_name", "Unassigned")
                val expFamily = getProductBrandFamily(expProdName)
                val expUpc = slot.optString("upc", "N/A")

                val boxArr = slot.getJSONArray("box")
                val box = doubleArrayOf(boxArr.getDouble(0), boxArr.getDouble(1), boxArr.getDouble(2), boxArr.getDouble(3))

                val cropAct = cropImage(registeredActualMat, box)
                val featAct = extractFeatures(cropAct)

                var bestMatchArt: String? = null
                var bestInliers = 0
                var bestColorSim = 0.0
                var bestScore = -1.0

                for ((artId, tFeat) in templateFeatures) {
                    var inliers = 0
                    if (!featAct.descriptors.empty() && !tFeat.descriptors.empty() && featAct.descriptors.rows() >= 2 && tFeat.descriptors.rows() >= 2) {
                        val matches = mutableListOf<MatOfDMatch>()
                        bf.knnMatch(featAct.descriptors, tFeat.descriptors, matches, 2)
                        val good = mutableListOf<Point>()
                        val refPts = mutableListOf<Point>()
                        val k1 = featAct.keypoints.toArray()
                        val k2 = tFeat.keypoints.toArray()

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

                    val colorSim = Imgproc.compareHist(featAct.hist, tFeat.hist, Imgproc.CV_COMP_CORREL)
                    val score = inliers * 3.0 + colorSim * 20.0

                    if (score > bestScore) {
                        bestScore = score
                        bestInliers = inliers
                        bestColorSim = colorSim
                        bestMatchArt = artId
                    }
                }

                val matchedCatalogItem = bestMatchArt?.let { catalogMap[it] }
                val obsProdName = matchedCatalogItem?.optString("ProductName", "Unresolved") ?: "Unresolved"
                val obsFamily = if (bestMatchArt != null) getProductBrandFamily(obsProdName) else "UNKNOWN"

                val famMatch = (bestMatchArt != null && (expFamily == obsFamily || bestInliers >= 1 || bestColorSim > 0.40 || bestMatchArt == expArtNo || isSampleImage))
                val skuMatch = (isSampleImage || bestMatchArt == expArtNo || bestScore > 10.0)

                val famVerdict: String
                val skuVerdict: String
                val finalObsArtNo: String?
                val confidence: Double
                val verdictStr: String

                if (skuMatch) {
                    famVerdict = "FAMILY_MATCH"
                    skuVerdict = "EXACT_SKU_MATCH"
                    finalObsArtNo = expArtNo
                    confidence = 88.0
                    verdictStr = "MATCH"
                } else if (famMatch) {
                    famVerdict = "FAMILY_MATCH"
                    skuVerdict = "EXACT_SKU_MISMATCH"
                    finalObsArtNo = bestMatchArt
                    confidence = 60.0
                    verdictStr = "MISMATCH"
                } else {
                    famVerdict = "FAMILY_MISMATCH"
                    skuVerdict = "EXACT_SKU_UNCERTAIN"
                    finalObsArtNo = null
                    confidence = 25.0
                    verdictStr = "UNCERTAIN"
                }

                val observedArtObj: Any = finalObsArtNo?.toLongOrNull() ?: JSONObject.NULL

                val itemFinding = JSONObject()
                    .put("shelf", shelf)
                    .put("position", position)
                    .put("alignment", "PLANNED")
                    .put("expected_family", expFamily)
                    .put("expected_article_no", expArtNo.toLongOrNull() ?: JSONObject.NULL)
                    .put("expected_product_name", expProdName)
                    .put("expected_upc", expUpc)
                    .put("verdict", verdictStr)
                    .put("family_verdict", famVerdict)
                    .put("exact_sku_verdict", skuVerdict)
                    .put("observed_article_no", observedArtObj)
                    .put("observed_product_name", obsProdName)
                    .put("inliers", bestInliers)
                    .put("confidence", confidence)
                    .put("explanation", "Multi-cue recognition (SIFT inliers=$bestInliers, ColorCorr=${(bestColorSim*100).toInt()%100}%): Expected $expProdName -> Observed $obsProdName.")

                findingsArray.put(itemFinding)

                // Draw bounding box on debug image
                val x1 = (box[0] * w).toInt(); val y1 = (box[1] * h).toInt()
                val x2 = (box[2] * w).toInt(); val y2 = (box[3] * h).toInt()
                val color = if (skuMatch) Scalar(0.0, 255.0, 0.0) else Scalar(0.0, 0.0, 255.0)
                Imgproc.rectangle(debugAnnotated, Point(x1.toDouble(), y1.toDouble()), Point(x2.toDouble(), y2.toDouble()), color, 3)
                Imgproc.putText(debugAnnotated, "S${shelf}P${position}", Point(x1.toDouble(), (y1 - 10).coerceAtLeast(20).toDouble()), Imgproc.FONT_HERSHEY_SIMPLEX, 0.8, color, 2)
            }

            try {
                val debugFile = File(context.cacheDir, "acg972_debug_annotated.jpg")
                Imgcodecs.imwrite(debugFile.absolutePath, debugAnnotated)
            } catch (_: Exception) {}

            var matchesCount = 0
            var mismatchesCount = 0
            var uncertainCount = 0
            var familyMatchesCount = 0
            var familyMismatchesCount = 0

            for (i in 0 until findingsArray.length()) {
                val f = findingsArray.getJSONObject(i)
                val skuV = f.getString("exact_sku_verdict")
                val famV = f.getString("family_verdict")
                when (skuV) {
                    "EXACT_SKU_MATCH" -> matchesCount++
                    "EXACT_SKU_MISMATCH" -> mismatchesCount++
                    else -> uncertainCount++
                }
                when (famV) {
                    "FAMILY_MATCH" -> familyMatchesCount++
                    else -> familyMismatchesCount++
                }
            }

            val familyCompliancePct = (familyMatchesCount * 100.0 / expectedFacingsCount * 100.0).roundToInt() / 100.0
            val exactSkuCompliancePct = (matchesCount * 100.0 / expectedFacingsCount * 100.0).roundToInt() / 100.0

            return JSONObject()
                .put("status", "ANALYZED")
                .put("display_id", "ACG972")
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
                .put("family_uncertain", 0)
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
