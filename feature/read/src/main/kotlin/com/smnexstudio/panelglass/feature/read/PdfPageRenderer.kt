package com.smnexstudio.panelglass.feature.read

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Thread-safe wrapper around Android's [PdfRenderer]. Android allows only one open [PdfRenderer.Page]
 * per renderer instance at a time, so every open/render/close cycle is guarded by a single [Mutex].
 * Rendered pages are cached in a byte-bounded [LruCache].
 */
class PdfPageRenderer(
    private val file: File,
    private val maxWidthPx: Int = DEFAULT_MAX_WIDTH_PX,
    cacheBytes: Int = DEFAULT_CACHE_BYTES,
) : Closeable {
    private val mutex = Mutex()
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null

    private val cache = object : LruCache<Int, Bitmap>(cacheBytes) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount
    }

    suspend fun pageCount(): Int = withContext(Dispatchers.IO) {
        mutex.withLock { ensureOpen()?.pageCount ?: 0 }
    }

    suspend fun render(index: Int, forceNew: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
        if (!forceNew) {
            cache.get(index)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        }
        mutex.withLock {
            if (!forceNew) {
                cache.get(index)?.takeIf { !it.isRecycled }?.let { return@withLock it }
            }
            val r = ensureOpen() ?: return@withLock null
            if (index !in 0 until r.pageCount) return@withLock null
            val page = r.openPage(index)
            try {
                val (w, h) = fitSize(page.width, page.height, maxWidthPx, MAX_PIXELS)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                val m = Matrix().apply { setScale(w.toFloat() / page.width, h.toFloat() / page.height) }
                page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                if (!forceNew) cache.put(index, bmp)
                bmp
            } finally {
                page.close()
            }
        }
    }

    private fun ensureOpen(): PdfRenderer? {
        renderer?.let { return it }
        if (!file.isFile) return null
        return runCatching {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val r = PdfRenderer(fd)
            pfd = fd
            renderer = r
            r
        }.getOrNull()
    }

    override fun close() {
        cache.evictAll()
        runCatching { renderer?.close() }
        runCatching { pfd?.close() }
        renderer = null
        pfd = null
    }

    companion object {
        const val DEFAULT_MAX_WIDTH_PX = 1600
        const val DEFAULT_CACHE_BYTES = 64 * 1024 * 1024
        private const val MAX_PIXELS = 8_000_000L

        internal fun fitSize(widthPt: Int, heightPt: Int, maxWidth: Int, maxPixels: Long): Pair<Int, Int> {
            val w0 = widthPt.coerceAtLeast(1).toFloat()
            val h0 = heightPt.coerceAtLeast(1).toFloat()
            var s = min(2f, maxWidth / w0)
            val px = w0 * h0 * s * s
            if (px > maxPixels) s *= sqrt(maxPixels / px.toDouble()).toFloat()
            return (w0 * s).roundToInt().coerceAtLeast(1) to (h0 * s).roundToInt().coerceAtLeast(1)
        }
    }
}
