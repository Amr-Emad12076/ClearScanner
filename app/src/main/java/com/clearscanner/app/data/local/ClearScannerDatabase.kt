package com.clearscanner.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [ScannedDocumentEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class ClearScannerDatabase : RoomDatabase() {
    abstract fun scannedDocumentDao(): ScannedDocumentDao
}
