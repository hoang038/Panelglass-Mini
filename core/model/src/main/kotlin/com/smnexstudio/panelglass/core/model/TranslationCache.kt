package com.smnexstudio.panelglass.core.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** A cached ML Kit translation result, keyed by a hash of source text + language pair. */
@Serializable
@Entity(tableName = "translation_cache")
data class TranslationCache(
    @PrimaryKey val cacheKey: String,
    val sourceText: String,
    val targetText: String,
    val srcLang: String,
    val tgtLang: String,
    val cachedAt: Long = 0,
)
