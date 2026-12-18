package com.planogram.compliance.data.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sku_level",
    foreignKeys = [
        ForeignKey(
            entity = DisplayEntity::class,
            parentColumns = ["Store", "DisplayID"],
            childColumns = ["Store", "DisplayID"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["DisplayID"]),
        Index(value = ["Store"]),
        Index(value = ["ArticleNo"]),
        Index(value = ["Store", "DisplayID"])
    ]
)
data class SkuEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "Store")
    val store: String,
    @ColumnInfo(name = "Merchandiser")
    val merchandiser: String?,
    @ColumnInfo(name = "DisplayID")
    val displayId: String,
    @ColumnInfo(name = "Completion")
    val completion: Int?,
    @ColumnInfo(name = "Category3")
    val category3: String?,
    @ColumnInfo(name = "ArticleNo")
    val articleNo: String?,
    @ColumnInfo(name = "SKU")
    val sku: String?,
    @ColumnInfo(name = "SKUImage")
    val skuImage: String?
)
