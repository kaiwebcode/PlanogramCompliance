package com.planogram.compliance.data.room

import androidx.room.Embedded
import androidx.room.Relation

data class DisplayWithSkus(
    @Embedded
    val display: DisplayEntity,
    @Relation(
        parentColumn = "DisplayID",
        entityColumn = "DisplayID"
    )
    val skus: List<SkuEntity>
)
