package com.smnexstudio.panelglass.feature.read

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.smnexstudio.panelglass.core.data.read.DriveFolderListing
import com.smnexstudio.panelglass.core.data.read.DriveFolderRef
import com.smnexstudio.panelglass.core.data.read.GoogleDriveFolderClient
import com.smnexstudio.panelglass.core.data.read.PdfDownloadProgress
import com.smnexstudio.panelglass.core.data.read.PdfDownloader
import com.smnexstudio.panelglass.core.data.read.PdfUrlResolver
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

/** Seam allowing [ReadLibraryViewModel] to be unit-tested without Android PDF or network dependencies. */
interface PdfImporter {
    suspend fun import(uri: Uri): PdfDocument
    suspend fun importFromUrl(
        rawUrl: String,
        customTitle: String? = null,
        onProgress: (PdfDownloadProgress) -> Unit = {},
    ): PdfDocument
    suspend fun listGoogleDriveFolder(ref: DriveFolderRef): DriveFolderListing
}

/**
 * Copies user-picked PDFs or downloads remote PDFs into `filesDir/read/<uuid>/document.pdf`,
 * validates them with [PdfRenderer], generates a lightweight cover thumbnail from page 0,
 * and inserts a [PdfDocument] row.
 */
@Singleton
class PdfDocumentStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ReadRepository,
    private val downloader: PdfDownloader,
    private val folderClient: GoogleDriveFolderClient,
) : PdfImporter {
    override suspend fun listGoogleDriveFolder(ref: DriveFolderRef): DriveFolderListing =
        folderClient.list(ref)
    override suspend fun import(uri: Uri): PdfDocument = withContext(Dispatchers.IO) {
        val (relDir, dir) = repo.files.newDocDir()
        val pdfFile = File(dir, ReadFiles.DOCUMENT)
        try {
            val stream = context.contentResolver.openInputStream(uri) ?: throw PdfImportError.CopyFailed
            stream.use { input ->
                pdfFile.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            val title = PdfUrlResolver.sanitizeTitle(displayName(uri) ?: "Document.pdf")
            finalizePdf(relDir, dir, pdfFile, title)
        } catch (t: Throwable) {
            repo.files.settle(relDir)
            runCatching { dir.deleteRecursively() }
            throw t
        }
    }

    override suspend fun importFromUrl(
        rawUrl: String,
        customTitle: String?,
        onProgress: (PdfDownloadProgress) -> Unit,
    ): PdfDocument = withContext(Dispatchers.IO) {
        val (relDir, dir) = repo.files.newDocDir()
        val pdfFile = File(dir, ReadFiles.DOCUMENT)
        try {
            val downloaded = downloader.download(rawUrl, pdfFile, onProgress)
            val title = customTitle?.trim()?.takeIf { it.isNotEmpty() }
                ?.let(PdfUrlResolver::sanitizeTitle)
                ?: downloaded.suggestedTitle
            finalizePdf(relDir, dir, downloaded.file, title)
        } catch (t: Throwable) {
            repo.files.settle(relDir)
            runCatching { dir.deleteRecursively() }
            throw t
        }
    }

    private suspend fun finalizePdf(
        relDir: String,
        dir: File,
        pdfFile: File,
        title: String,
    ): PdfDocument {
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
        return doc.copy(id = id)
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
