package com.planogram.compliance

import com.planogram.compliance.domain.model.NormalizedBox
import com.planogram.compliance.feature.admin.planogram.ShelfDraft
import com.planogram.compliance.ui.components.projectBox
import org.junit.Assert.*
import org.junit.Test

class PhaseTwoPresentationTest {
    @Test fun builderAddsFacingsAndMovesWithoutMutatingOriginal() {
        val original = ShelfDraft(listOf(listOf("SKU-A", "SKU-B")))
        val updated = original.addFacing(0, 0).move(0, 2, -1)
            .addShelf().add(1, "SKU-C").removeFacing(0, 0)
        assertEquals(listOf(listOf("SKU-B", "SKU-A"), listOf("SKU-C")), updated.rows)
        assertEquals(listOf(1, 2), updated.shelves().map { it.number })
        assertEquals(listOf("SKU-A", "SKU-B"), original.rows.single())
        assertEquals(1, updated.removeShelf(0).shelves().single().number)
    }

    @Test fun projectionAccountsForLetterboxingAndRotation() {
        val source = NormalizedBox(.1f, .2f, .25f, .3f)
        val fit = checkNotNull(projectBox(source, 400f, 200f, 300f, 300f))
        assertEquals(30f, fit.x, .001f)
        assertEquals(105f, fit.y, .001f)
        assertEquals(75f, fit.width, .001f)
        assertEquals(45f, fit.height, .001f)
        val rotated = checkNotNull(projectBox(source, 400f, 200f, 300f, 300f, 90))
        assertEquals(150f, rotated.x, .001f)
        assertEquals(30f, rotated.y, .001f)
        assertEquals(45f, rotated.width, .001f)
        assertEquals(75f, rotated.height, .001f)
        assertNull(projectBox(source.copy(x = .9f), 400f, 200f, 300f, 300f))
    }
}
