package com.planogram.compliance.feature.admin.planogram

import com.planogram.compliance.domain.model.Shelf

internal data class ShelfDraft(val rows: List<List<String>>) {
    fun addShelf() = copy(rows = rows + listOf(emptyList()))
    fun removeShelf(shelf: Int) = copy(rows = rows.filterIndexed { index, _ -> index != shelf })
    fun add(shelf: Int, sku: String) = edit(shelf) { it + sku }
    fun addFacing(shelf: Int, facing: Int) = edit(shelf) {
        it.toMutableList().apply { add(facing + 1, get(facing)) }
    }
    fun removeFacing(shelf: Int, facing: Int) = edit(shelf) { row ->
        row.filterIndexed { index, _ -> index != facing }
    }
    fun move(shelf: Int, facing: Int, offset: Int) = edit(shelf) { row ->
        val target = facing + offset
        if (target !in row.indices) row else row.toMutableList().apply { add(target, removeAt(facing)) }
    }
    fun shelves(): List<Shelf> = rows.mapIndexed { index, row -> Shelf(index + 1, row) }

    private fun edit(shelf: Int, transform: (List<String>) -> List<String>) =
        copy(rows = rows.mapIndexed { index, row -> if (index == shelf) transform(row) else row })
}
