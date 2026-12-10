package com.planogram.compliance.cv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** Port of analyze.py & camera_match.py for PG001 aligned inputs with robust perspective rectification,
 * bounded multi-scale local template search, exposure normalization, and debug diagnostics. */
class Pg001TemplateAnalyzer(private val context: Context) {
    private val root = "pg001/"
    private fun text(name: String) = context.assets.open(root + name).bufferedReader().use { it.readText() }
    private fun bitmap(name: String): Bitmap = context.assets.open(root + name).use {
        BitmapFactory.decodeStream(it) ?: error("Unreadable asset: $name")
    }
    private fun rounded(value: Double, scale: Double = 10000.0) = round(value * scale) / scale
    private fun rect(a: JSONArray): Rect = Rect(a.getInt(0), a.getInt(1), a.getInt(2) - a.getInt(0), a.getInt(3) - a.getInt(1))
    private data class Observation(val kind: String, val sku: String?, val score: Double, val margin: Double, val edges: Double, val detail: Double)

    fun rectifyPreview(actualBitmap: Bitmap, corners: List<Point>): Bitmap {
        check(OpenCVLoader.initLocal()) { "OpenCV native initialization failed" }
        try {
            val origFile = File(context.cacheDir, "camera_original.jpg")
            if (origFile.exists()) origFile.delete()
            actualBitmap.compress(Bitmap.CompressFormat.JPEG, 90, origFile.outputStream())
        } catch (_: Exception) {}

        val raw = Mat(); Utils.bitmapToMat(actualBitmap, raw)
        val bgr = Mat(); Imgproc.cvtColor(raw, bgr, Imgproc.COLOR_RGBA2BGR)
        val w = 1536.0
        val h = 960.0
        val warped = Mat()
        require(corners.size == 4)
        val src = MatOfPoint2f(*corners.toTypedArray())
        val dst = MatOfPoint2f(Point(33.0, 29.0), Point(1503.0, 29.0), Point(1503.0, 932.0), Point(33.0, 932.0))
        val transform = Imgproc.getPerspectiveTransform(src, dst)
        try {
            Imgproc.warpPerspective(bgr, warped, transform, Size(w, h))
        } finally {
            src.release(); dst.release(); transform.release()
        }

        try {
            val rectFile = File(context.cacheDir, "rectified_debug.jpg")
            if (rectFile.exists()) rectFile.delete()
            val rectBmp = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
            val rgbaWarped = Mat()
            Imgproc.cvtColor(warped, rgbaWarped, Imgproc.COLOR_BGR2RGBA)
            Utils.matToBitmap(rgbaWarped, rectBmp)
            rectBmp.compress(Bitmap.CompressFormat.JPEG, 90, rectFile.outputStream())
            rectBmp.recycle(); rgbaWarped.release()
        } catch (_: Exception) {}

        val outBmp = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val rgbaWarped = Mat()
        Imgproc.cvtColor(warped, rgbaWarped, Imgproc.COLOR_BGR2RGBA)
        Utils.matToBitmap(rgbaWarped, outBmp)
        raw.release(); bgr.release(); warped.release(); rgbaWarped.release()
        return outBmp
    }

    fun analyze(actualBitmap: Bitmap, corners: List<Point>? = null): JSONObject {
        check(OpenCVLoader.initLocal()) { "OpenCV native initialization failed" }
        try {
            val origFile = File(context.cacheDir, "camera_original.jpg")
            if (origFile.exists()) origFile.delete()
            actualBitmap.compress(Bitmap.CompressFormat.JPEG, 90, origFile.outputStream())
        } catch (_: Exception) {}

        val owned = mutableListOf<Mat>()
        fun own(m: Mat = Mat()): Mat { owned.add(m); return m }
        fun bgr(b: Bitmap): Mat {
            val rgba = own(); Utils.bitmapToMat(b, rgba)
            val out = own(); Imgproc.cvtColor(rgba, out, Imgproc.COLOR_RGBA2BGR); return out
        }
        fun assetBgr(name: String): Mat {
            val b = bitmap(name)
            return try { bgr(b) } finally { b.recycle() }
        }
        fun insufficient(reason: String, good: Int? = null): JSONObject = JSONObject()
            .put("status", "INSUFFICIENT_EVIDENCE").put("reason", reason)
            .put("confirmed_compliance_percent", JSONObject.NULL).put("findings", JSONArray())
            .apply { if (good != null) put("frame_anchors_passed", good) }
        fun needsAlignment(reason: String): JSONObject = JSONObject()
            .put("status", "NEEDS_ALIGNMENT").put("reason", reason)
            .put("confirmed_compliance_percent", JSONObject.NULL).put("findings", JSONArray())

        fun score(a: Mat, b: Mat): Double {
            val result = Mat()
            return try {
                Imgproc.matchTemplate(a, b, result, Imgproc.TM_CCOEFF_NORMED)
                result.get(0, 0)[0].takeIf { it.isFinite() } ?: -1.0
            } finally { result.release() }
        }
        try {
            val cfg = JSONObject(text("geometry.json")); val canvas = cfg.getJSONArray("canvas")
            val w = canvas.getInt(0).toDouble(); val h = canvas.getInt(1).toDouble()
            val expected = own(); Imgproc.resize(assetBgr("expected_planogram.jpeg"), expected, Size(w, h), 0.0, 0.0, Imgproc.INTER_AREA)
            val raw = bgr(actualBitmap); val actual = own()

            Log.d("Pg001TemplateAnalyzer", "Diagnostics - Original bitmap dims: ${actualBitmap.width} x ${actualBitmap.height}, Mat raw: ${raw.cols()} x ${raw.rows()}")

            var activeCorners = corners
            val cornerMode = if (corners != null) "MANUAL" else {
                val detected = detectDisplayCorners(raw)
                if (detected != null) {
                    activeCorners = detected
                    "AUTO"
                } else {
                    "NONE"
                }
            }
            Log.d("Pg001TemplateAnalyzer", "Diagnostics - Corner Mode: $cornerMode, Source Coordinates: $activeCorners")

            if (activeCorners != null) {
                require(activeCorners.size == 4)
                val src = MatOfPoint2f(*activeCorners.toTypedArray())
                val dst = MatOfPoint2f(Point(33.0, 29.0), Point(1503.0, 29.0), Point(1503.0, 932.0), Point(33.0, 932.0))
                Log.d("Pg001TemplateAnalyzer", "Diagnostics - Destination coordinates: (33,29), (1503,29), (1503,932), (33,932). Warp dims: 1536 x 960")
                val transform = Imgproc.getPerspectiveTransform(src, dst)
                try {
                    Imgproc.warpPerspective(raw, actual, transform, Size(w, h))
                } finally {
                    src.release(); dst.release(); transform.release()
                }
            } else {
                Log.w("Pg001TemplateAnalyzer", "Diagnostics - Auto detected corners null and no manual corners supplied. Triggering alignment screen.")
                return needsAlignment("Automatic boundary detection returned null. Manual corner alignment required.")
            }

            // Save fresh rectified debug image
            try {
                val rectFile = File(context.cacheDir, "rectified_debug.jpg")
                if (rectFile.exists()) rectFile.delete()
                val rectBmp = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
                val rgbaWarped = Mat()
                Imgproc.cvtColor(actual, rgbaWarped, Imgproc.COLOR_BGR2RGBA)
                Utils.matToBitmap(rgbaWarped, rectBmp)
                rectBmp.compress(Bitmap.CompressFormat.JPEG, 90, rectFile.outputStream())
                rectBmp.recycle(); rgbaWarped.release()
            } catch (_: Exception) {}

            // Exposure normalization using static reference frame anchors
            normalizeExposure(actual, expected, cfg.getJSONArray("frame_anchors"))

            // Automatic fine registration (anchor refinement)
            val refinedActual = refineAlignment(actual, expected, cfg.getJSONArray("frame_anchors"))
            val finalActual = own(refinedActual)

            // Save fresh refined debug image
            try {
                val refFile = File(context.cacheDir, "refined_debug.jpg")
                if (refFile.exists()) refFile.delete()
                val refBmp = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
                val rgbaRef = Mat()
                Imgproc.cvtColor(finalActual, rgbaRef, Imgproc.COLOR_BGR2RGBA)
                Utils.matToBitmap(rgbaRef, refBmp)
                refBmp.compress(Bitmap.CompressFormat.JPEG, 90, refFile.outputStream())
                refBmp.recycle(); rgbaRef.release()
            } catch (_: Exception) {}

            val anchors = cfg.getJSONArray("frame_anchors"); var good = 0
            for (i in 0 until anchors.length()) {
                val r=rect(anchors.getJSONArray(i)); val a=finalActual.submat(r); val e=expected.submat(r); val diff=Mat()
                try {
                    Core.absdiff(a, e, diff)
                    val mean = Core.mean(diff).`val`.take(3).average()
                    val corr = score(a, e)
                    Log.d("Pg001TemplateAnalyzer", "Diagnostics - Anchor $i: correlation=$corr, mae=$mean")
                    if (corr >= 0.70 && mean <= 55.0) good++
                } finally { a.release(); e.release(); diff.release() }
            }
            Log.d("Pg001TemplateAnalyzer", "Diagnostics - Total frame anchors passing: $good / ${anchors.length()}")

            if (good < anchors.length() - 1) {
                return insufficient("Reference shelf frame not reliably aligned ($good/${anchors.length()} anchors passed). Use alignment screen to adjust corner handles.", good)
            }

            val rows=JSONArray(text("PG001.json")); val catalog=linkedMapOf<String,JSONObject>(); val planned=mutableMapOf<Pair<Int,Int>,String>()
            for (i in 0 until rows.length()) {
                val row=rows.getJSONObject(i); val sku=row.getString("SKU_ID"); require(catalog.put(sku,row)==null)
                repeat(row.getInt("ExpectedFacings")) { offset ->
                    val key=row.getInt("ShelfNumber") to (row.getInt("ProductPosition")+offset)
                    require(planned.put(key,sku)==null) { "Overlapping metadata slots" }
                }
            }
            val templates=catalog.keys.associateWith { assetBgr("templates/$it.png") }
            val slots=cfg.getJSONArray("slots"); val keys=(0 until slots.length()).map { i -> slots.getJSONObject(i).let { it.getInt("shelf") to it.getInt("position") } }
            require(keys.size==planned.size && keys.toSet()==planned.keys) { "Geometry/metadata mismatch" }

            val findings=JSONArray(); var matches=0;var mismatches=0;var uncertain=0;var missing=0
            for(i in 0 until slots.length()) {
                val s=slots.getJSONObject(i);val (shelf,pos)=keys[i];val sku=planned.getValue(shelf to pos);val r=rect(s.getJSONArray("box"))
                val approved=classifyCameraSlot(expected, r, templates);require(approved.kind=="PRODUCT" && approved.sku==sku) { "Approved image contradicts metadata at $shelf/$pos" }
                val o=classifyCameraSlot(finalActual, r, templates)
                val verdict = when {
                    o.sku == sku -> { matches++; "MATCH" }
                    o.kind == "UNKNOWN" -> { uncertain++; "UNCERTAIN" }
                    else -> { mismatches++; if (o.kind == "EMPTY") missing++; "MISMATCH" }
                }
                val reason = when (verdict) {
                    "MATCH" -> "Expected SKU at planned position"
                    "UNCERTAIN" -> "Unverified (insufficient visual evidence)"
                    else -> if (o.kind == "EMPTY") "Visibly empty planned position" else "Different known SKU at planned position"
                }
                findings.put(JSONObject().put("shelf",shelf).put("position",pos).put("expected_sku",sku)
                    .put("expected_name",catalog.getValue(sku).getString("ProductName"))
                    .put("observed_sku",o.sku ?: JSONObject.NULL).put("observed_name",o.sku?.let { catalog.getValue(it).getString("ProductName") } ?: JSONObject.NULL)
                    .put("observation",o.kind).put("verdict",verdict).put("reason",reason).put("template_score",rounded(o.score)).put("runner_up_margin",rounded(o.margin)).put("edge_density",rounded(o.edges,100000.0)).put("texture_detail",rounded(o.detail)))
            }
            val resultJson = JSONObject().put("status","ANALYZED").put("display_id","DISP-CHOC-01").put("expected_facings",findings.length())
                .put("matches",matches).put("mismatches",mismatches).put("uncertain",uncertain).put("missing",missing)
                .put("confirmed_compliance_percent",rounded(100.0*matches/findings.length(),100.0)).put("frame_anchors_passed",good).put("findings",findings)
                .put("scope","Planned visible facings only; no extra-product scan outside planned slots, price, promo, barcode or stock-quantity verification.")
            Log.d("Pg001TemplateAnalyzer", "Diagnostics - Final recognition results: matches=$matches, mismatches=$mismatches, uncertain=$uncertain, compliance=${resultJson.getDouble("confirmed_compliance_percent")}%")
            return resultJson
        } finally { owned.asReversed().forEach { it.release() } }
    }

    private fun classifyCameraSlot(im: Mat, r: Rect, templates: Map<String, Mat>): Observation {
        val x = r.x; val y = r.y; val x2 = r.x + r.width; val y2 = r.y + r.height
        val w = r.width; val h = r.height
        val dx = round(w * 0.14).toInt()
        val dy = round(h * 0.12).toInt()
        val l = max(0, x - dx)
        val t = max(0, y - dy)
        val right = min(im.cols(), x2 + dx)
        val b = min(im.rows(), y2 + dy)

        val reg = im.submat(Rect(l, t, right - l, b - t))
        val scaledReg = Mat()
        val targetW = round(reg.cols().toDouble() * 96.0 / w).toInt()
        val targetH = round(reg.rows().toDouble() * 160.0 / h).toInt()
        Imgproc.resize(reg, scaledReg, Size(targetW.toDouble(), targetH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)

        val g = Mat(); Imgproc.cvtColor(scaledReg, g, Imgproc.COLOR_BGR2GRAY)
        val scores = mutableListOf<Triple<Double, String, Rect?>>()

        val scales = arrayOf(0.90, 0.95, 1.0, 1.05, 1.1)
        for ((sku, template) in templates) {
            var best = -1.0
            var bestRect: Rect? = null
            for (scale in scales) {
                val ttW = round(96.0 * scale).toInt()
                val ttH = round(160.0 * scale).toInt()
                val tt = Mat()
                Imgproc.resize(template, tt, Size(ttW.toDouble(), ttH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
                Imgproc.GaussianBlur(tt, tt, Size(5.0, 5.0), 0.0)

                if (tt.rows() > scaledReg.rows() || tt.cols() > scaledReg.cols()) {
                    tt.release()
                    continue
                }

                val resA = Mat(); Imgproc.matchTemplate(scaledReg, tt, resA, Imgproc.TM_CCOEFF_NORMED)
                val tGray = Mat(); Imgproc.cvtColor(tt, tGray, Imgproc.COLOR_BGR2GRAY)
                val resB = Mat(); Imgproc.matchTemplate(g, tGray, resB, Imgproc.TM_CCOEFF_NORMED)

                val combined = Mat()
                Core.addWeighted(resA, 0.65, resB, 0.35, 0.0, combined)
                val mm = Core.minMaxLoc(combined)
                val v = mm.maxVal
                val loc = mm.maxLoc

                if (v.isFinite() && v > best) {
                    best = v
                    bestRect = Rect(loc.x.toInt(), loc.y.toInt(), tt.cols(), tt.rows())
                }

                resA.release(); tGray.release(); resB.release(); combined.release(); tt.release()
            }
            scores.add(Triple(best, sku, bestRect))
        }

        scores.sortByDescending { it.first }
        val (bestScore, bestSku, bestRect) = scores[0]
        val runnerUpMargin = bestScore - scores[1].first

        if (bestRect == null) {
            reg.release(); scaledReg.release(); g.release()
            return Observation("UNKNOWN", null, bestScore, runnerUpMargin, 0.0, 0.0)
        }

        val p = Mat()
        try {
            val subMatRect = Rect(
                bestRect.x.coerceIn(0, g.cols() - 1),
                bestRect.y.coerceIn(0, g.rows() - 1),
                bestRect.width.coerceAtMost(g.cols() - bestRect.x),
                bestRect.height.coerceAtMost(g.rows() - bestRect.y)
            )
            if (subMatRect.width > 0 && subMatRect.height > 0) {
                g.submat(subMatRect).copyTo(p)
            } else {
                g.copyTo(p)
            }
        } catch (_: Exception) {
            g.copyTo(p)
        }

        val edge = Mat(); Imgproc.Canny(p, edge, 45.0, 100.0)
        val edges = Core.countNonZero(edge).toDouble() / max(1.0, edge.total().toDouble())
        val blurMat = Mat(); Imgproc.GaussianBlur(p, blurMat, Size(9.0, 9.0), 0.0)
        val diff = Mat(); Core.absdiff(p, blurMat, diff)
        val detail = Core.mean(diff).`val`[0]

        val pixels = ByteArray((scaledReg.total() * 3).toInt())
        scaledReg.get(0, 0, pixels)
        val hist = Array(3) { IntArray(256) }
        for (i in pixels.indices) hist[i % 3][pixels[i].toInt() and 255]++
        fun med(ch: Int): Double {
            val n = scaledReg.total().toInt()
            val targets = intArrayOf((n - 1) / 2, n / 2)
            var sum = 0; var a = -1; var b = -1
            for (v in 0..255) {
                sum += hist[ch][v]
                if (a < 0 && sum > targets[0]) a = v
                if (sum > targets[1]) { b = v; break }
            }
            return (a + b) / 2.0
        }
        val blue = med(0); val green = med(1); val red = med(2)
        val wood = blue in 12.0..85.0 && green in 28.0..125.0 && red in 50.0..185.0 && green > 1.35 * blue && red > 1.25 * green

        val kind = when {
            bestScore >= 0.88 && runnerUpMargin >= 0.055 && edges >= 0.025 && detail >= 2.0 -> "PRODUCT"
            bestScore < 0.45 && edges < 0.004 && detail < 1.5 && wood -> "EMPTY"
            else -> "UNKNOWN"
        }

        val observedSku = if (kind == "PRODUCT") bestSku else null

        reg.release(); scaledReg.release(); g.release(); edge.release(); blurMat.release(); diff.release(); p.release()
        return Observation(kind, observedSku, bestScore, runnerUpMargin, edges, detail)
    }

    private fun normalizeExposure(actual: Mat, expected: Mat, anchorsJson: JSONArray) {
        val actualGray = Mat(); Imgproc.cvtColor(actual, actualGray, Imgproc.COLOR_BGR2GRAY)
        val expectedGray = Mat(); Imgproc.cvtColor(expected, expectedGray, Imgproc.COLOR_BGR2GRAY)
        var actualSum = 0.0; var expectedSum = 0.0; var count = 0
        for (i in 0 until anchorsJson.length()) {
            val r = rect(anchorsJson.getJSONArray(i))
            val aSub = actualGray.submat(r); val eSub = expectedGray.submat(r)
            actualSum += Core.mean(aSub).`val`[0]; expectedSum += Core.mean(eSub).`val`[0]
            count++; aSub.release(); eSub.release()
        }
        if (count > 0) {
            val avgActual = actualSum / count
            val avgExpected = expectedSum / count
            if (avgActual > 1.0) {
                val ratio = (avgExpected / avgActual).coerceIn(0.6, 1.6)
                val beta = (avgExpected - ratio * avgActual).coerceIn(-40.0, 40.0)
                actual.convertTo(actual, -1, ratio, beta)
                Log.d("Pg001TemplateAnalyzer", "Exposure Norm - ratio=$ratio, beta=$beta (avgActual=$avgActual, avgExpected=$avgExpected)")
            }
        }
        actualGray.release(); expectedGray.release()
    }

    private fun refineAlignment(actual: Mat, expected: Mat, anchorsJson: JSONArray): Mat {
        val refined = actual.clone()
        val shiftsX = mutableListOf<Double>()
        val shiftsY = mutableListOf<Double>()
        for (i in 0 until anchorsJson.length()) {
            val r = rect(anchorsJson.getJSONArray(i))
            val searchRect = Rect(
                max(0, r.x - 30), max(0, r.y - 30),
                min(actual.cols() - max(0, r.x - 30), r.width + 60),
                min(actual.rows() - max(0, r.y - 30), r.height + 60)
            )
            val searchArea = actual.submat(searchRect)
            val template = expected.submat(r)
            val sGray = Mat(); Imgproc.cvtColor(searchArea, sGray, Imgproc.COLOR_BGR2GRAY)
            val tGray = Mat(); Imgproc.cvtColor(template, tGray, Imgproc.COLOR_BGR2GRAY)
            val resultCols = searchArea.cols() - template.cols() + 1
            val resultRows = searchArea.rows() - template.rows() + 1
            if (resultCols > 0 && resultRows > 0) {
                val result = Mat(resultRows, resultCols, CvType.CV_32F)
                Imgproc.matchTemplate(sGray, tGray, result, Imgproc.TM_CCOEFF_NORMED)
                val mm = Core.minMaxLoc(result)
                val maxLoc = mm.maxLoc
                val maxVal = mm.maxVal
                if (maxVal >= 0.60) {
                    val foundX = searchRect.x + maxLoc.x
                    val foundY = searchRect.y + maxLoc.y
                    val dx = foundX - r.x
                    val dy = foundY - r.y
                    shiftsX.add(dx); shiftsY.add(dy)
                    Log.d("Pg001TemplateAnalyzer", "Fine Reg - Anchor $i: found match at dx=$dx, dy=$dy, corr=$maxVal")
                }
                result.release()
            }
            searchArea.release(); template.release(); sGray.release(); tGray.release()
        }
        if (shiftsX.size >= 3) {
            val medianDx = shiftsX.sorted()[shiftsX.size / 2]
            val medianDy = shiftsY.sorted()[shiftsY.size / 2]
            if (abs(medianDx) <= 35.0 && abs(medianDy) <= 35.0) {
                val m = Mat.eye(2, 3, CvType.CV_64F)
                m.put(0, 2, -medianDx); m.put(1, 2, -medianDy)
                Imgproc.warpAffine(actual, refined, m, actual.size(), Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)
                Log.d("Pg001TemplateAnalyzer", "Fine Reg - Applied median shift correction: dx=$medianDx, dy=$medianDy")
                m.release()
            }
        }
        return refined
    }

    private fun detectDisplayCorners(raw: Mat): List<Point>? {
        val gray = Mat(); Imgproc.cvtColor(raw, gray, Imgproc.COLOR_BGR2GRAY)
        Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
        val edges = Mat(); Imgproc.Canny(gray, edges, 30.0, 100.0)
        val contours = mutableListOf<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        var bestCorners: List<Point>? = null
        var maxArea = (raw.cols() * raw.rows() * 0.15)
        val mat2f = MatOfPoint2f()
        val approx2f = MatOfPoint2f()
        for (c in contours) {
            c.convertTo(mat2f, CvType.CV_32F)
            val peri = Imgproc.arcLength(mat2f, true)
            Imgproc.approxPolyDP(mat2f, approx2f, 0.02 * peri, true)
            if (approx2f.total() == 4L) {
                val area = Imgproc.contourArea(approx2f)
                if (area > maxArea) {
                    val pts = approx2f.toArray()
                    val ordered = orderFourPoints(pts)
                    maxArea = area
                    bestCorners = ordered
                }
            }
            c.release()
        }
        gray.release(); edges.release(); hierarchy.release(); mat2f.release(); approx2f.release()
        return bestCorners
    }

    private fun orderFourPoints(pts: Array<Point>): List<Point> {
        val sum = pts.map { it.x + it.y }
        val diff = pts.map { it.y - it.x }
        val tl = pts[sum.indexOf(sum.minOrNull()!!)]
        val br = pts[sum.indexOf(sum.maxOrNull()!!)]
        val tr = pts[diff.indexOf(diff.minOrNull()!!)]
        val bl = pts[diff.indexOf(diff.maxOrNull()!!)]
        return listOf(tl, tr, br, bl)
    }
}
