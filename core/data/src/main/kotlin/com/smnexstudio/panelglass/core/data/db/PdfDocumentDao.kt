package com.smnexstudio.panelglass.core.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.smnexstudio.panelglass.core.model.PdfDocument
import kotlinx.coroutines.flow.Flow

@Dao
interface PdfDocumentDao {
    @Query("SELECT * FROM pdf_documents ORDER BY lastOpenedAt DESC, id DESC")
    fun observeAll(): Flow<List<PdfDocument>>

    @Query("SELECT * FROM pdf_documents ORDER BY lastOpenedAt DESC, id DESC")
    suspend fun all(): List<PdfDocument>

    @Query("SELECT * FROM pdf_documents WHERE id = :id")
    fun observeById(id: Long): Flow<PdfDocument?>

    @Query("SELECT * FROM pdf_documents WHERE id = :id")
    suspend fun byId(id: Long): PdfDocument?

    @Query("SELECT fileRelPath FROM pdf_documents")
    suspend fun allFiles(): List<String>

    @Insert
    suspend fun insert(doc: PdfDocument): Long

    @Update
    suspend fun update(doc: PdfDocument)

    @Delete
    suspend fun delete(doc: PdfDocument)
}
