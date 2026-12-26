package com.smnexstudio.panelglass.feature.read

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.smnexstudio.panelglass.core.data.read.ReadFiles
import com.smnexstudio.panelglass.core.data.repo.ReadRepository
import com.smnexstudio.panelglass.core.model.PdfDocument
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.roundToInt

/** Why a picked PDF could not be imported into the Read library. */
sealed class PdfImportError : Exception() {
    data object Encrypted : PdfImportError()
    data object Invalid : PdfImportError()
    data object Empty : PdfImportError()
    data object CopyFailed : PdfImportError()
}

/**
 * Copies user-picked PDFs into `filesDir/read/<uuid>/document.pdf`, validates them with [PdfRenderer],
 * generates a lightweight cover thumbnail from page 0, and inserts a [PdfDocument] row.
 */
@Singleton
class PdfDocumentStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ReadRepository,
) {
    suspend fun import(uri: Uri): PdfDocument = withContext(Dispatchers.IO) {
        val (relDir, dir) = repo.files.newDocDir()
        val pdfFile = File(dir, ReadFiles.DOCUMENT)
        try {
            val stream = context.contentResolver.openInputStream(uri) ?: throw PdfImportError.CopyFailed
            stream.use { input ->
                pdfFile.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            if (pdfFile.length() == 0L) throw PdfImportError.Invalid

            val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            val pageCount: Int
            val coverRel: String?
            try {
                val renderer = try {
                    PdfRenderer(pfd)
                } catch (_: SecurityException) {
                    throw PdfImportError.Encrypted
                } catch (_: Exception) {
                    throw PdfImportError.Invalid
                }
                renderer.use { r ->
                    if (r.pageCount <= 0) throw PdfImportError.Empty
                    pageCount = r.pageCount
                    val coverFile = File(dir, ReadFiles.COVER)
                    coverRel = if (renderCover(r, coverFile)) "$relDir/${ReadFiles.COVER}" else null
                }
            } finally {
                runCatching { pfd.close() }
            }

            val now = System.currentTimeMillis()
            val title = (displayName(uri) ?: "Document.pdf").removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Document" }
            val doc = PdfDocument(
                title = title,
                fileRelPath = "$relDir/${ReadFiles.DOCUMENT}",
                coverRelPath = coverRel,
                pageCount = pageCount,
                lastPage = 0,
                createdAt = now,
                lastOpenedAt = now,
            )
            val id = repo.insert(doc)
            doc.copy(id = id)
        } catch (t: Throwable) {
            repo.files.settle(relDir)
            runCatching { dir.deleteRecursively() }
            throw t
        }
    }

    private fun renderCover(renderer: PdfRenderer, out: File): Boolean = runCatching {
        val page = renderer.openPage(0)
        try {
            val scale = min(1f, COVER_MAX_WIDTH / page.width.coerceAtLeast(1).toFloat())
            val w = (page.width * scale).roundToInt().coerceAtLeast(1)
            val h = (page.height * scale).roundToInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                bmp.eraseColor(Color.WHITE)
                val m = Matrix().apply { setScale(w.toFloat() / page.width, h.toFloat() / page.height) }
                page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                out.outputStream().buffered().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            } finally {
                bmp.recycle()
            }
        } finally {
            page.close()
        }
        true
    }.getOrDefault(false)

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private companion object {
        const val COVER_MAX_WIDTH = 360f
    }
}
