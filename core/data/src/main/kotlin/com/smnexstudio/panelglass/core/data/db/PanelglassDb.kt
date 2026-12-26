package com.smnexstudio.panelglass.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import com.smnexstudio.panelglass.core.model.PdfDocument
import com.smnexstudio.panelglass.core.model.TranslationCache

@Database(
    entities = [PdfDocument::class, TranslationCache::class],
    version = 7,
    exportSchema = false,
)
abstract class PanelglassDb : RoomDatabase() {
    abstract fun pdfDocuments(): PdfDocumentDao
    abstract fun translationCache(): TranslationCacheDao

    companion object {
        /** No forward migrations: version 7 uses `fallbackToDestructiveMigration` to wipe legacy data. */
        val MIGRATIONS: Array<Migration> = emptyArray()
    }
}
