package com.smnexstudio.panelglass.core.data.repo

import com.smnexstudio.panelglass.core.model.GlossaryEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

/** Stub glossary repository (Mini: no persistent glossary). */
@Singleton
class GlossaryRepository @Inject constructor() {
    fun observe(seriesKey: String): Flow<List<GlossaryEntry>> = flow { emit(emptyList()) }
    suspend fun entries(seriesKey: String): List<GlossaryEntry> = emptyList()
    suspend fun upsert(entry: GlossaryEntry) {}
    suspend fun delete(entry: GlossaryEntry) {}
    suspend fun notes(seriesKey: String): String = ""
    suspend fun setNotes(seriesKey: String, notes: String) {}
}
