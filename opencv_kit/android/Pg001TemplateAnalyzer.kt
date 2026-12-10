package com.planogram.compliance.cv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.round

/** Port of analyze.py for PG001 aligned inputs. Run on Dispatchers.Default, not main thread.
 * Android build/device validation is required in the host app. No cloud/OCR fallback. */
class Pg001TemplateAnalyzer(private val context: Context) {
    private val root = "pg001/"
    private fun text(name: String) = context.assets.open(root + name).bufferedReader().use { it.readText() }
    private fun bitmap(name: String): Bitmap = context.assets.open(root + name).use {
        BitmapFactory.decodeStream(it) ?: error("Unreadable asset: $name")
    }
    private fun rounded(value: Double, scale: Double = 10000.0) = round(value * scale) / scale
    private fun rect(a: JSONArray): Rect = Rect(a.getInt(0), a.getInt(1), a.getInt(2) - a.getInt(0), a.getInt(3) - a.getInt(1))
    private data class Observation(val kind: String, val sku: String?, val score: Double, val margin: Double, val edges: Double, val detail: Double)

    /** corners, if supplied, refer to the four complete reference-canvas corners in the
     * orientation-corrected actual bitmap (TL, TR, BR, BL). No automatic registration claim. */
    fun analyze(actualBitmap: Bitmap, corners: List<Point>? = null): JSONObject {
        check(OpenCVLoader.initLocal()) { "OpenCV native initialization failed" }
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
        fun score(a: Mat, b: Mat): Double {
            val result = Mat()
            return try {
                Imgproc.matchTemplate(a, b, result, Imgproc.TM_CCOEFF_NORMED)
                result.get(0, 0)[0].takeIf { it.isFinite() } ?: -1.0
            } finally { result.release() }
        }
        try {
            val cfg = JSONObject(text("geometry.json")); val canvas = cfg.getJSONArray("canvas")
            val w = canvas.getInt(0); val h = canvas.getInt(1)
            val expected = own(); Imgproc.resize(assetBgr("expected_planogram.jpeg"), expected, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            val raw = bgr(actualBitmap); val actual = own()
            if (corners != null) {
                require(corners.size == 4)
                val src = MatOfPoint2f(*corners.toTypedArray()); val dst = MatOfPoint2f(Point(0.0,0.0),Point(w-1.0,0.0),Point(w-1.0,h-1.0),Point(0.0,h-1.0))
                val transform = Imgproc.getPerspectiveTransform(src,dst)
                try { Imgproc.warpPerspective(raw,actual,transform,Size(w.toDouble(),h.toDouble())) }
                finally { src.release(); dst.release(); transform.release() }
            } else {
                if (abs(raw.cols().toDouble()/raw.rows()/(w.toDouble()/h)-1.0) > 0.035)
                    return insufficient("Image aspect ratio differs. Align/crop display before analysis.")
                Imgproc.resize(raw,actual,Size(w.toDouble(),h.toDouble()),0.0,0.0,Imgproc.INTER_AREA)
            }
            val anchors = cfg.getJSONArray("frame_anchors"); var good = 0
            for (i in 0 until anchors.length()) {
                val r=rect(anchors.getJSONArray(i)); val a=actual.submat(r); val e=expected.submat(r); val diff=Mat()
                try {
                    Core.absdiff(a,e,diff); val mean=Core.mean(diff).`val`.take(3).average()
                    if (score(a,e)>=0.80 && mean<=30.0) good++
                } finally { a.release(); e.release(); diff.release() }
            }
            if (good < anchors.length()-1) return insufficient("Reference shelf frame not reliably aligned. Use a corresponding straight-on display or rectify it.",good)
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
            fun classify(im: Mat, r: Rect): Observation {
                val region=im.submat(r); val p=Mat(); val g=Mat(); val edge=Mat(); val blur=Mat(); val diff=Mat()
                try {
                    Imgproc.resize(region,p,Size(96.0,160.0),0.0,0.0,Imgproc.INTER_AREA)
                    val scores=templates.map { (sku,t) -> sku to score(p,t) }.sortedByDescending { it.second }
                    val (sku,best)=scores.first(); val margin=best-scores[1].second
                    Imgproc.cvtColor(p,g,Imgproc.COLOR_BGR2GRAY); Imgproc.Canny(g,edge,45.0,100.0)
                    val edges=Core.countNonZero(edge).toDouble()/edge.total()
                    Imgproc.GaussianBlur(g,blur,Size(9.0,9.0),0.0); Core.absdiff(g,blur,diff); val detail=Core.mean(diff).`val`[0]
                    val pixels=ByteArray((p.total()*3).toInt()); p.get(0,0,pixels)
                    val hist=Array(3){IntArray(256)}; for (i in pixels.indices) hist[i%3][pixels[i].toInt() and 255]++
                    fun med(ch:Int):Double {
                        val n=p.total().toInt(); val targets=intArrayOf((n-1)/2,n/2); var sum=0; var a=-1; var b=-1
                        for (v in 0..255) { sum+=hist[ch][v]; if(a<0 && sum>targets[0])a=v; if(sum>targets[1]) { b=v;break } }
                        return (a+b)/2.0
                    }
                    val blue=med(0);val green=med(1);val red=med(2)
                    val wood=blue in 12.0..85.0 && green in 28.0..125.0 && red in 50.0..185.0 && green>1.35*blue && red>1.25*green
                    val kind=when { best>=.88 && margin>=.12 && edges>=.025 && detail>=2.0 -> "PRODUCT"; best<.45 && edges<.004 && detail<1.5 && wood -> "EMPTY"; else -> "UNKNOWN" }
                    return Observation(kind,if(kind=="PRODUCT")sku else null,best,margin,edges,detail)
                } finally { listOf(region,p,g,edge,blur,diff).forEach { it.release() } }
            }
            val findings=JSONArray(); var matches=0;var mismatches=0;var uncertain=0;var missing=0
            for(i in 0 until slots.length()) {
                val s=slots.getJSONObject(i);val (shelf,pos)=keys[i];val sku=planned.getValue(shelf to pos);val r=rect(s.getJSONArray("box"))
                val approved=classify(expected,r);require(approved.kind=="PRODUCT" && approved.sku==sku) { "Approved image contradicts metadata at $shelf/$pos" }
                val o=classify(actual,r); val verdict=when { o.sku==sku -> {matches++;"MATCH"}; o.kind=="UNKNOWN" -> {uncertain++;"UNCERTAIN"}; else -> {mismatches++;if(o.kind=="EMPTY")missing++;"MISMATCH"} }
                val reason=when(verdict){"MATCH"->"Expected SKU at planned position";"UNCERTAIN"->"Insufficient visual evidence";else->if(o.kind=="EMPTY")"Visibly empty planned position" else "Different known SKU at planned position"}
                findings.put(JSONObject().put("shelf",shelf).put("position",pos).put("expected_sku",sku)
                    .put("expected_name",catalog.getValue(sku).getString("ProductName"))
                    .put("observed_sku",o.sku ?: JSONObject.NULL).put("observed_name",o.sku?.let { catalog.getValue(it).getString("ProductName") } ?: JSONObject.NULL)
                    .put("observation",o.kind).put("verdict",verdict).put("reason",reason).put("template_score",rounded(o.score)).put("runner_up_margin",rounded(o.margin)).put("edge_density",rounded(o.edges,100000.0)).put("texture_detail",rounded(o.detail)))
            }
            return JSONObject().put("status","ANALYZED").put("display_id","DISP-CHOC-01").put("expected_facings",findings.length())
                .put("matches",matches).put("mismatches",mismatches).put("uncertain",uncertain).put("missing",missing)
                .put("confirmed_compliance_percent",rounded(100.0*matches/findings.length(),100.0)).put("frame_anchors_passed",good).put("findings",findings)
                .put("scope","Planned visible facings only; no extra-product scan outside planned slots, price, promo, barcode or stock-quantity verification.")
        } finally { owned.asReversed().forEach { it.release() } }
    }
}
