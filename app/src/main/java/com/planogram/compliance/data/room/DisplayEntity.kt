package com.planogram.compliance.data.room

import androidx.room.ColumnInfo
import androidx.room.Entity

@Entity(
    tableName = "display_level",
    primaryKeys = ["Store", "DisplayID"]
)
data class DisplayEntity(
    @ColumnInfo(name = "Store")
    val store: String,
    @ColumnInfo(name = "Column1")
    val column1: String?,
    @ColumnInfo(name = "Team")
    val team: String?,
    @ColumnInfo(name = "Merchandiser")
    val merchandiser: String?,
    @ColumnInfo(name = "DisplayID")
    val displayId: String,
    @ColumnInfo(name = "Completion")
    val completion: Int?,
    @ColumnInfo(name = "Planogram")
    val planogram: String?,
    @ColumnInfo(name = "AfterImagePath")
    val afterImagePath: String?,
    @ColumnInfo(name = "AfterImageTime")
    val afterImageTime: String?
)
