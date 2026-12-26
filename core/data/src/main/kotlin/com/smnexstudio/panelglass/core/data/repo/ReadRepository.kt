package com.smnexstudio.panelglass.core.data.repo

import com.smnexstudio.panelglass.core.data.db.PanelglassDb
import com.smnexstudio.panelglass.core.data.read.ReadFiles
import com.smnexstudio.panelglass.core.model.PdfDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReadRepository @Inject constructor(
    private val db: PanelglassDb,
    val files: ReadFiles,
) {
    private val dao = db.pdfDocuments()

    val documents: Flow<List<PdfDocument>> = dao.observeAll()
    fun document(id: Long): Flow<PdfDocument?> = dao.observeById(id)
    suspend fun getDocument(id: Long): PdfDocument? = dao.byId(id)
    suspend fun allDocuments(): List<PdfDocument> = dao.all()

    suspend fun insert(doc: PdfDocument): Long = try {
        dao.insert(doc)
    } finally {
        files.settle(doc.dir)
    }

    suspend fun update(doc: PdfDocument) = dao.update(doc)

    suspend fun delete(doc: PdfDocument) {
        dao.delete(doc)
        withContext(Dispatchers.IO) { files.deleteDocDir(doc.dir) }
    }

    suspend fun totalBytes(): Long = withContext(Dispatchers.IO) { files.totalBytes() }

    suspend fun sweepOrphanFiles(): Int = withContext(Dispatchers.IO) {
        val known = dao.allFiles().map { it.substringBeforeLast('/') }.toSet()
        files.sweepOrphans(known)
    }
}
