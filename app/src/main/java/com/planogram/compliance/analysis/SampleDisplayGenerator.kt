package com.planogram.compliance.analysis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

internal object SampleDisplayGenerator {

    val catalog = listOf(
        Sku("OAT-01", "Oat Drink 1 L", "Green carton package with oat grain graphic"),
        Sku("TEA-02", "Mint Tea 250 mL", "Blue rectangular box with tea leaf emblem"),
        Sku("SOY-04", "Soy Milk 1 L", "Red carton package with soy bean graphic"),
        Sku("CHO-05", "Chocolate Bar 100g", "Brown rectangular wrapper with gold foil trim")
    )

    fun createExpectedPlanogramBitmap(): Bitmap {
        return drawRetailDisplay(
            shelf1 = listOf("OAT-01", "OAT-01", "TEA-02", "CHO-05"),
            shelf2 = listOf("SOY-04", "SOY-04", "CHO-05", "OAT-01"),
            shelf3 = listOf("TEA-02", "SOY-04", "OAT-01", "TEA-02"),
            shelf4 = listOf("CHO-05", "TEA-02", "SOY-04", "OAT-01"),
            title = "APPROVED PLANOGRAM - 4 SHELVES / 16 POSITIONS"
        )
    }

    fun createActualDisplayBitmap(): Bitmap {
        return drawRetailDisplay(
            shelf1 = listOf("OAT-01", "OAT-01", "SOY-04", "CHO-05"), // Pos 3 Mismatch (SOY-04 instead of TEA-02)
            shelf2 = listOf("SOY-04", "EMPTY", "CHO-05", "OAT-01"),     // Pos 2 Missing (EMPTY)
            shelf3 = listOf("TEA-02", "SOY-04", "OAT-01", "TEA-02"),     // Matches
            shelf4 = listOf("CHO-05", "TEA-02", "CHO-05-GLARE", "SOY-04"), // Pos 3 Uncertain (Glare)
            title = "ACTUAL RETAIL DISPLAY AUDIT - 16 SLOTS"
        )
    }

    private fun drawRetailDisplay(
        shelf1: List<String>,
        shelf2: List<String>,
        shelf3: List<String>,
        shelf4: List<String>,
        title: String
    ): Bitmap {
        val width = 1280
        val height = 1000
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Background
        val bgPaint = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, height.toFloat(), Color.parseColor("#E8ECEF"), Color.parseColor("#CFD8DC"), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Header Store Bar
        val headerPaint = Paint().apply { color = Color.parseColor("#004D40") }
        canvas.drawRect(0f, 0f, width.toFloat(), 60f, headerPaint)

        val headerTextPaint = Paint().apply {
            color = Color.WHITE
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        canvas.drawText(title, 30f, 38f, headerTextPaint)

        // Draw 4 Shelves
        drawShelfUnit(canvas, shelf1, topY = 70f, shelfY = 280f)
        drawShelfUnit(canvas, shelf2, topY = 300f, shelfY = 510f)
        drawShelfUnit(canvas, shelf3, topY = 530f, shelfY = 740f)
        drawShelfUnit(canvas, shelf4, topY = 760f, shelfY = 970f)

        return bitmap
    }

    private fun drawShelfUnit(
        canvas: Canvas,
        items: List<String>,
        topY: Float,
        shelfY: Float
    ) {
        val shelfWidth = 1200f
        val startX = 40f

        val shadowPaint = Paint().apply { color = Color.parseColor("#1A000000") }
        canvas.drawRect(startX, topY, startX + shelfWidth, shelfY + 15f, shadowPaint)

        val slotWidth = shelfWidth / 4f
        items.forEachIndexed { index, sku ->
            val slotLeft = startX + index * slotWidth + 15f
            val slotRight = slotLeft + slotWidth - 30f
            val productTop = topY + 25f
            val productBottom = shelfY - 5f

            when (sku) {
                "OAT-01" -> drawCarton(canvas, slotLeft, productTop, slotRight, productBottom, "Oat Drink", "OAT-01", Color.parseColor("#2E7D32"), Color.parseColor("#E8F5E9"))
                "TEA-02" -> drawBox(canvas, slotLeft, productTop, slotRight, productBottom, "Mint Tea", "TEA-02", Color.parseColor("#1565C0"), Color.parseColor("#E3F2FD"))
                "SOY-04" -> drawCarton(canvas, slotLeft, productTop, slotRight, productBottom, "Soy Milk", "SOY-04", Color.parseColor("#C62828"), Color.parseColor("#FFEBEE"))
                "CHO-05" -> drawBar(canvas, slotLeft, productTop + 30f, slotRight, productBottom, "Choco Bar", "CHO-05", Color.parseColor("#4E342E"), Color.parseColor("#FFF8E1"), hasGlare = false)
                "CHO-05-GLARE" -> drawBar(canvas, slotLeft, productTop + 30f, slotRight, productBottom, "Choco Bar", "CHO-05", Color.parseColor("#4E342E"), Color.parseColor("#FFF8E1"), hasGlare = true)
                "EMPTY" -> drawEmptySlot(canvas, slotLeft, productTop, slotRight, productBottom)
            }
        }

        // Metal Shelf Rail
        val railPaint = Paint().apply { color = Color.parseColor("#37474F") }
        canvas.drawRect(startX - 10f, shelfY, startX + shelfWidth + 10f, shelfY + 15f, railPaint)

        // Price tags
        val tagPaint = Paint().apply { color = Color.parseColor("#FFF59D") }
        val tagTextPaint = Paint().apply {
            color = Color.BLACK
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }

        items.forEachIndexed { index, sku ->
            val slotLeft = startX + index * slotWidth + 30f
            canvas.drawRect(slotLeft, shelfY + 2f, slotLeft + 80f, shelfY + 13f, tagPaint)
            val label = if (sku == "EMPTY") "EMPTY" else sku.replace("-GLARE", "")
            canvas.drawText(label, slotLeft + 6f, shelfY + 11f, tagTextPaint)
        }
    }

    private fun drawCarton(
        canvas: Canvas,
        left: Float, top: Float, right: Float, bottom: Float,
        title: String, sku: String, brandColor: Int, accentColor: Int
    ) {
        val rect = RectF(left, top, right, bottom)
        val paint = Paint().apply { color = brandColor; isAntiAlias = true }
        canvas.drawRoundRect(rect, 8f, 8f, paint)

        val roofPath = Path().apply {
            moveTo(left, top + 15f)
            lineTo(left + (right - left) / 2f, top)
            lineTo(right, top + 15f)
            close()
        }
        val roofPaint = Paint().apply { color = accentColor; isAntiAlias = true }
        canvas.drawPath(roofPath, roofPaint)

        val labelRect = RectF(left + 10f, top + 35f, right - 10f, bottom - 15f)
        val labelPaint = Paint().apply { color = Color.WHITE; isAntiAlias = true }
        canvas.drawRoundRect(labelRect, 6f, 6f, labelPaint)

        val textPaint = Paint().apply {
            color = brandColor
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        canvas.drawText(title, left + 14f, top + 70f, textPaint)

        val skuPaint = Paint().apply {
            color = Color.DKGRAY
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            isAntiAlias = true
        }
        canvas.drawText(sku, left + 14f, top + 100f, skuPaint)
    }

    private fun drawBox(
        canvas: Canvas,
        left: Float, top: Float, right: Float, bottom: Float,
        title: String, sku: String, brandColor: Int, accentColor: Int
    ) {
        val rect = RectF(left, top, right, bottom)
        val paint = Paint().apply { color = brandColor; isAntiAlias = true }
        canvas.drawRoundRect(rect, 6f, 6f, paint)

        val labelRect = RectF(left + 8f, top + 20f, right - 8f, bottom - 12f)
        val labelPaint = Paint().apply { color = accentColor; isAntiAlias = true }
        canvas.drawRoundRect(labelRect, 4f, 4f, labelPaint)

        val textPaint = Paint().apply {
            color = brandColor
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        canvas.drawText(title, left + 12f, top + 60f, textPaint)

        val skuPaint = Paint().apply {
            color = Color.BLACK
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            isAntiAlias = true
        }
        canvas.drawText(sku, left + 12f, top + 90f, skuPaint)
    }

    private fun drawBar(
        canvas: Canvas,
        left: Float, top: Float, right: Float, bottom: Float,
        title: String, sku: String, brandColor: Int, goldColor: Int,
        hasGlare: Boolean
    ) {
        val rect = RectF(left, top, right, bottom)
        val paint = Paint().apply { color = brandColor; isAntiAlias = true }
        canvas.drawRoundRect(rect, 6f, 6f, paint)

        val borderPaint = Paint().apply {
            color = goldColor
            style = Paint.Style.STROKE
            strokeWidth = 4f
            isAntiAlias = true
        }
        canvas.drawRoundRect(rect, 6f, 6f, borderPaint)

        val textPaint = Paint().apply {
            color = goldColor
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        canvas.drawText(title, left + 12f, top + 50f, textPaint)

        val skuPaint = Paint().apply {
            color = Color.WHITE
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            isAntiAlias = true
        }
        canvas.drawText(sku, left + 12f, top + 80f, skuPaint)

        if (hasGlare) {
            val glarePaint = Paint().apply { color = Color.parseColor("#B0FFFFFF"); isAntiAlias = true }
            val glarePath = Path().apply {
                moveTo(left + 15f, top)
                lineTo(left + 70f, top)
                lineTo(left + 30f, bottom)
                lineTo(left - 20f, bottom)
                close()
            }
            canvas.drawPath(glarePath, glarePaint)
        }
    }

    private fun drawEmptySlot(
        canvas: Canvas,
        left: Float, top: Float, right: Float, bottom: Float
    ) {
        val rect = RectF(left, top + 20f, right, bottom)
        val borderPaint = Paint().apply {
            color = Color.parseColor("#B0BEC5")
            style = Paint.Style.STROKE
            strokeWidth = 3f
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f, 6f), 0f)
            isAntiAlias = true
        }
        canvas.drawRoundRect(rect, 6f, 6f, borderPaint)

        val textPaint = Paint().apply {
            color = Color.parseColor("#78909C")
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        canvas.drawText("EMPTY", left + 25f, top + (bottom - top) / 2f, textPaint)
    }
}
