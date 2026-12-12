package com.planogram.compliance.analysis

import com.planogram.compliance.domain.model.NormalizedBox
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal data class Sku(
    val id: String,
    val name: String,
    val visualNotes: String? = null,
    val upcCode: String? = null,
    val articleNo: String? = null,
    val available: Boolean = true
)

internal enum class Presence { IDENTIFIED, EMPTY, UNKNOWN, OUTSIDE_CATALOG }
internal enum class Alignment { PLANNED, EXTRA, UNALIGNED }
internal enum class Verdict(val label: String) {
    MATCH("Match"), MISMATCH("Mismatch"), EXTRA_FACING("Extra Facing"), UNCERTAIN("Uncertain"),
}

internal data class Position(val shelf: Int, val number: Int)
internal data class Slot(
    val position: Position,
    val alignment: Alignment,
    val presence: Presence,
    val sku: String?,
    val facings: Int?,
    val box: NormalizedBox?,
    val evidence: String,
)
internal data class DisplayRead(val complete: Boolean, val coverageEvidence: String, val slots: List<Slot>)
internal data class Finding(
    val expected: Slot?,
    val observed: Slot?,
    val verdict: Verdict,
    val explanation: String,
)

internal fun parseCatalog(raw: String): List<Sku> {
    val tokener = JSONTokener(raw)
    val parsed = tokener.nextValue()
    val items = when (parsed) {
        is JSONArray -> (0 until parsed.length()).map { parsed.getJSONObject(it) }
        is JSONObject -> parsed.getJSONArray("products").objects()
        else -> error("Invalid JSON catalog format.")
    }
    require(items.isNotEmpty() && items.size <= 250) { "Include between 1 and 250 products in the JSON file." }
    val catalog = mutableListOf<Sku>()
    for (item in items) {
        val sku = if (item.has("SKU_ID")) item.getString("SKU_ID") else item.requiredText("sku", 80)
        val name = if (item.has("ProductName")) item.getString("ProductName") else item.requiredText("name", 160)
        val notes = when {
            item.has("visualNotes") && !item.isNull("visualNotes") -> item.getString("visualNotes")
            item.has("ExpectedFacings") -> "Expected facings: ${item.getInt("ExpectedFacings")}"
            else -> null
        }
        catalog.add(Sku(sku, name, notes))
    }
    require(catalog.map { it.id }.distinct().size == catalog.size) { "SKU identifiers must be unique." }
    return catalog
}

internal fun parseDisplay(raw: String, skuIds: Set<String>, planned: Set<Position>? = null): DisplayRead {
    val json = jsonObject(raw)
    val complete = json.get("complete") as? Boolean ?: error("Invalid display coverage flag.")
    val entries = json.getJSONArray("slots")
    require(entries.length() <= 500) { "Too many detected positions." }
    val slots = entries.objects().map { entry ->
        val position = Position(entry.integer("shelf", 0..100), entry.integer("position", 0..500))
        val alignment = if (planned == null) Alignment.PLANNED else enumValueOf<Alignment>(entry.getString("alignment"))
        val presence = enumValueOf<Presence>(entry.getString("presence"))
        require(listOf("sku", "facings", "box").all(entry::has)) { "Missing recognition fields." }
        val sku = if (entry.isNull("sku")) null else entry.requiredText("sku", 80)
        val facings = if (entry.isNull("facings")) null else entry.integer("facings", 0..500)
        val box = if (entry.isNull("box")) null else entry.getJSONObject("box").normalizedBox()
        val evidence = entry.requiredText("evidence", 500)

        if (alignment != Alignment.UNALIGNED) require(position.shelf > 0 && position.number > 0)
        if (alignment == Alignment.PLANNED && planned != null) require(position in planned)
        if (alignment == Alignment.EXTRA) require(presence != Presence.EMPTY)
        if (planned == null) require(presence != Presence.OUTSIDE_CATALOG)
        when (presence) {
            Presence.IDENTIFIED -> require(sku != null && sku in skuIds && facings != 0 && box != null)
            Presence.EMPTY -> require(sku == null && facings == 0 && box != null)
            Presence.UNKNOWN -> require(sku == null && facings != 0)
            Presence.OUTSIDE_CATALOG -> require(sku == null && facings != 0 && box != null)
        }
        Slot(position, alignment, presence, sku, facings, box, evidence)
    }
    val keyed = slots.filter { it.alignment != Alignment.UNALIGNED }
    require(keyed.distinctBy { it.alignment to it.position }.size == keyed.size) { "Duplicate positions." }
    val boxes = slots.mapNotNull(Slot::box)
    require(boxes.indices.none { first ->
        (first + 1 until boxes.size).any { second -> intersectionOverUnion(boxes[first], boxes[second]) >= .8f }
    }) { "Duplicate image regions." }
    if (complete && planned == null) {
        val shelves = slots.groupBy { it.position.shelf }.toSortedMap()
        require(shelves.isNotEmpty() && shelves.keys.toList() == (1..shelves.size).toList())
        require(shelves.values.all { shelf ->
            shelf.map { it.position.number }.sorted() == (1..shelf.size).toList()
        })
    }
    return DisplayRead(complete, json.requiredText("coverageEvidence", 500), slots)
}

internal fun compareDisplays(expected: DisplayRead, actual: DisplayRead): List<Finding> {
    val aligned = actual.slots.filter { it.alignment == Alignment.PLANNED }.associateBy(Slot::position)
    return buildList {
        if (!expected.complete) add(Finding(null, null, Verdict.UNCERTAIN,
            "Approved planogram coverage is incomplete. ${expected.coverageEvidence}"))
        if (!actual.complete) add(Finding(null, null, Verdict.UNCERTAIN,
            "Actual display coverage is incomplete. ${actual.coverageEvidence}"))

        for (target in expected.slots.sortedWith(positionOrder)) {
            val seen = aligned[target.position]
            val (verdict, explanation) = when {
                target.presence == Presence.UNKNOWN ->
                    Verdict.UNCERTAIN to "The approved product or slot is unclear."
                seen == null ->
                    Verdict.UNCERTAIN to "No reliable observation was returned for this position."
                seen.presence == Presence.UNKNOWN ->
                    Verdict.UNCERTAIN to "The actual product or visibility is unclear."
                seen.presence == Presence.EMPTY && conflictingOccupancy(seen, actual.slots) ->
                    Verdict.UNCERTAIN to "A visible product overlaps the reported empty slot."
                target.presence == Presence.EMPTY && seen.presence == Presence.EMPTY ->
                    Verdict.MATCH to "The planned position is empty."
                target.presence == Presence.EMPTY ->
                    Verdict.MISMATCH to "An extra product occupies a planned empty position."
                seen.presence == Presence.EMPTY ->
                    Verdict.MISMATCH to "The expected product is missing. The slot was visibly empty."
                target.sku != seen.sku ->
                    Verdict.MISMATCH to "The wrong product occupies this position."
                target.facings == null || seen.facings == null ->
                    Verdict.UNCERTAIN to "The SKU matches, but the visible facings could not be verified."
                target.facings != seen.facings ->
                    Verdict.MISMATCH to "Facing discrepancy. Expected ${target.facings}, observed ${seen.facings}."
                else -> Verdict.MATCH to "SKU and visible facings match."
            }
            add(Finding(target, seen, verdict, explanation))
        }
        for (seen in actual.slots.filter { it.alignment != Alignment.PLANNED }.sortedWith(positionOrder)) {
            val confirmedExtra = expected.complete && seen.alignment == Alignment.EXTRA &&
                seen.presence in setOf(Presence.IDENTIFIED, Presence.OUTSIDE_CATALOG)
            add(if (confirmedExtra) {
                Finding(null, seen, Verdict.MISMATCH, "Extra product outside the approved positions.")
            } else {
                Finding(null, seen, Verdict.UNCERTAIN, "Product identity or alignment outside the approved positions is unclear.")
            })
        }
    }
}

private val positionOrder = compareBy<Slot> { it.position.shelf }.thenBy { it.position.number }

private fun jsonObject(raw: String): JSONObject {
    val tokener = JSONTokener(raw)
    val value = tokener.nextValue()
    require(value is JSONObject && tokener.nextClean() == '\u0000') { "Expected a single JSON object." }
    return value
}

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun JSONObject.requiredText(key: String, maxLength: Int): String {
    val value = (get(key) as? String)?.trim()
    require(value != null && value.length in 1..maxLength) { "Check the ${key} field." }
    return value
}

private fun JSONObject.integer(key: String, range: IntRange): Int {
    val value = get(key) as? Number ?: error("Expected an integer.")
    val integer = value.toInt()
    require(integer in range && value.toDouble() == integer.toDouble()) { "Integer out of range." }
    return integer
}

private fun JSONObject.normalizedBox(): NormalizedBox {
    fun coordinate(key: String) = integer(key, 0..1000)
    val left = coordinate("left")
    val top = coordinate("top")
    val right = coordinate("right")
    val bottom = coordinate("bottom")
    require(right > left && bottom > top) { "Invalid image region." }
    return NormalizedBox(left / 1000f, top / 1000f, (right - left) / 1000f, (bottom - top) / 1000f)
}

private fun conflictingOccupancy(empty: Slot, slots: List<Slot>): Boolean {
    val region = empty.box ?: return false
    return slots.any { slot ->
        val product = slot.box
        slot.presence != Presence.EMPTY && product != null &&
            intersectionArea(region, product) >= .5f * minOf(region.width * region.height, product.width * product.height)
    }
}

private fun intersectionOverUnion(first: NormalizedBox, second: NormalizedBox): Float {
    val area = intersectionArea(first, second)
    return area / (first.width * first.height + second.width * second.height - area)
}

private fun intersectionArea(first: NormalizedBox, second: NormalizedBox): Float {
    val width = minOf(first.x + first.width, second.x + second.width) - maxOf(first.x, second.x)
    val height = minOf(first.y + first.height, second.y + second.height) - maxOf(first.y, second.y)
    return width.coerceAtLeast(0f) * height.coerceAtLeast(0f)
}

internal class AnalysisFailure(message: String) : Exception(message)
