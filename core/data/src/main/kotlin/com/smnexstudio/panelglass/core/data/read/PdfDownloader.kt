package com.smnexstudio.panelglass.core.data.read

import com.smnexstudio.panelglass.core.data.di.HttpsOnly
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Progress snapshot emitted while downloading a PDF from a URL. */
data class PdfDownloadProgress(
    val bytesRead: Long,
    val totalBytes: Long,
    val phase: Phase,
) {
    enum class Phase { CONNECTING, DOWNLOADING, VALIDATING }
}

/** Result of a completed, magic-byte-verified PDF download. */
data class DownloadedPdf(
    val file: File,
    val suggestedTitle: String,
    val source: PdfSource,
    val bytes: Long,
)

/**
 * Streams PDFs from direct HTTPS links and public cloud-storage share URLs to disk.
 * Each download uses an isolated in-memory [CookieJar] so Google Drive confirmation cookies stay scoped
 * to a single request chain and are never persisted or leaked across downloads.
 */
@Singleton
class PdfDownloader internal constructor(
    private val baseClient: OkHttpClient,
    private val enforceHttps: Boolean,
    private val maxBytes: Long,
) {
    @Inject constructor(sharedOkHttp: OkHttpClient) : this(
        baseClient = sharedOkHttp.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor(HttpsOnly())
            .addNetworkInterceptor(HttpsOnly())
            .build(),
        enforceHttps = true,
        maxBytes = DEFAULT_MAX_BYTES,
    )

    suspend fun download(
        rawUrl: String,
        destFile: File,
        onProgress: (PdfDownloadProgress) -> Unit = {},
    ): DownloadedPdf = withContext(Dispatchers.IO) {
        val resolved = PdfUrlResolver.resolve(rawUrl).getOrElse { throw it }
        var currentUrl = resolved.url.toHttpUrlOrNull() ?: throw PdfDownloadError.InvalidUrl
        if (enforceHttps && !currentUrl.isHttps) throw PdfDownloadError.InsecureRedirect

        val sessionClient = baseClient.newBuilder()
            .cookieJar(InMemoryCookieJar())
            .build()

        var redirects = 0
        var driveConfirms = 0
        var oneDriveRetried = false

        return@withContext try {
            onProgress(PdfDownloadProgress(0L, -1L, PdfDownloadProgress.Phase.CONNECTING))
            var result: DownloadedPdf? = null
            var steps = 0
            while (result == null && steps < MAX_TOTAL_STEPS) {
                steps++
                currentCoroutineContext().ensureActive()
                val req = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/pdf,application/octet-stream;q=0.9,*/*;q=0.5")
                    .build()

                val call = sessionClient.newCall(req)
                val finished = AtomicBoolean(false)
                result = coroutineScope {
                    val cancelGuard = launch(Dispatchers.Default) {
                        try {
                            awaitCancellation()
                        } finally {
                            if (!finished.get()) call.cancel()
                        }
                    }
                    try {
                        val response: Response = try {
                            call.execute()
                        } catch (e: IOException) {
                            currentCoroutineContext().ensureActive()
                            throw PdfDownloadError.Network
                        }

                        response.use { resp ->
                            if (resp.code in REDIRECT_CODES) {
                                if (redirects >= MAX_REDIRECTS) throw PdfDownloadError.Network
                                val loc = resp.header("Location") ?: throw PdfDownloadError.Network
                                val next = currentUrl.resolve(loc) ?: throw PdfDownloadError.Network
                                if (enforceHttps && !next.isHttps) throw PdfDownloadError.InsecureRedirect
                                if (PdfUrlResolver.isLoginRedirectUrl(next)) throw PdfDownloadError.AccessDenied
                                currentUrl = next
                                redirects++
                                return@use null
                            }

                            if (!resp.isSuccessful) {
                                throw when (resp.code) {
                                    401, 403 -> PdfDownloadError.AccessDenied
                                    404, 410 -> PdfDownloadError.NotFound
                                    429 -> PdfDownloadError.QuotaExceeded
                                    else -> PdfDownloadError.HttpError(resp.code)
                                }
                            }

                            val body = resp.body ?: throw PdfDownloadError.NotPdf
                            val contentType = resp.header("Content-Type")?.lowercase().orEmpty()
                            val contentLength = body.contentLength()
                            if (contentLength > maxBytes) throw PdfDownloadError.TooLarge(maxBytes)

                            val isHtmlHeader = contentType.startsWith("text/html") || contentType.startsWith("application/xhtml")
                            if (isHtmlHeader) {
                                val nextUrl = try {
                                    handleHtmlResponse(body, currentUrl, driveConfirms, oneDriveRetried)
                                } catch (e: IOException) {
                                    currentCoroutineContext().ensureActive()
                                    throw PdfDownloadError.Network
                                }
                                if (nextUrl.second == RetryKind.DRIVE_CONFIRM) {
                                    driveConfirms++
                                } else {
                                    oneDriveRetried = true
                                }
                                currentUrl = nextUrl.first
                                return@use null
                            }

                            val written = streamAndValidate(body, destFile, contentLength, onProgress)
                            if (!hasPdfSignature(destFile)) {
                                if (destFile.length() in 1..MAX_HTML_BYTES) {
                                    val snippet = runCatching { destFile.readText(Charsets.UTF_8) }.getOrDefault("")
                                    if (looksLikeHtml(snippet)) {
                                        val nextUrl = handleHtmlText(snippet, currentUrl, driveConfirms, oneDriveRetried)
                                        destFile.delete()
                                        if (nextUrl.second == RetryKind.DRIVE_CONFIRM) driveConfirms++ else oneDriveRetried = true
                                        currentUrl = nextUrl.first
                                        return@use null
                                    }
                                }
                                destFile.delete()
                                throw PdfDownloadError.NotPdf
                            }

                            val title = PdfUrlResolver.titleFromHeader(resp.header("Content-Disposition"))
                                ?: PdfUrlResolver.titleFromUrl(currentUrl)
                                ?: PdfUrlResolver.titleFromUrl(resolved.originalUrl.toHttpUrlOrNull() ?: currentUrl)
                                ?: "Document"

                            DownloadedPdf(
                                file = destFile,
                                suggestedTitle = title,
                                source = resolved.source,
                                bytes = written,
                            )
                        }
                    } finally {
                        finished.set(true)
                        cancelGuard.cancel()
                    }
                }
            }
            result ?: throw PdfDownloadError.Network
        } catch (e: CancellationException) {
            runCatching { destFile.delete() }
            throw e
        } catch (t: Throwable) {
            runCatching { destFile.delete() }
            throw t
        }
    }

    private enum class RetryKind { DRIVE_CONFIRM, ONEDRIVE_DOWNLOAD }

    private fun handleHtmlResponse(
        body: ResponseBody,
        currentUrl: HttpUrl,
        driveConfirms: Int,
        oneDriveRetried: Boolean,
    ): Pair<HttpUrl, RetryKind> {
        val html = readBoundedText(body, MAX_HTML_BYTES)
        return handleHtmlText(html, currentUrl, driveConfirms, oneDriveRetried)
    }

    private fun handleHtmlText(
        html: String,
        currentUrl: HttpUrl,
        driveConfirms: Int,
        oneDriveRetried: Boolean,
    ): Pair<HttpUrl, RetryKind> {
        if (PdfUrlResolver.isQuotaExceededHtml(html)) throw PdfDownloadError.QuotaExceeded
        if (PdfUrlResolver.isGoogleDriveHost(currentUrl.host) && driveConfirms < MAX_DRIVE_CONFIRMS) {
            val confirmUrl = PdfUrlResolver.parseGoogleDriveConfirmUrl(html, currentUrl)
            if (confirmUrl != null) {
                if (enforceHttps && !confirmUrl.isHttps) throw PdfDownloadError.InsecureRedirect
                return confirmUrl to RetryKind.DRIVE_CONFIRM
            }
        }
        if (PdfUrlResolver.isOneDriveHost(currentUrl.host) && !oneDriveRetried) {
            val dlUrl = PdfUrlResolver.appendOneDriveDownload(currentUrl)
            if (dlUrl != null) return dlUrl to RetryKind.ONEDRIVE_DOWNLOAD
        }
        if (PdfUrlResolver.isAccessDeniedHtml(html)) throw PdfDownloadError.AccessDenied
        throw PdfDownloadError.NotPdf
    }

    private suspend fun streamAndValidate(
        body: ResponseBody,
        destFile: File,
        totalBytes: Long,
        onProgress: (PdfDownloadProgress) -> Unit,
    ): Long {
        val parent = destFile.parentFile
        parent?.mkdirs()
        if (totalBytes > 0L && parent != null) {
            val usable = runCatching { parent.usableSpace }.getOrDefault(0L)
            if (usable > 0L && usable < totalBytes + STORAGE_MARGIN_BYTES) {
                throw PdfDownloadError.StorageFull
            }
        }
        var bytesRead = 0L
        var lastEmitAt = 0L
        var lastEmitBytes = 0L
        val buffer = ByteArray(BUFFER_SIZE)
        val input = body.byteStream()
        try {
            input.use { stream ->
                destFile.outputStream().buffered(BUFFER_SIZE).use { out ->
                    onProgress(PdfDownloadProgress(0L, totalBytes, PdfDownloadProgress.Phase.DOWNLOADING))
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = stream.read(buffer)
                        if (read == -1) break
                        bytesRead += read
                        if (bytesRead > maxBytes) throw PdfDownloadError.TooLarge(maxBytes)
                        out.write(buffer, 0, read)
                        val now = System.currentTimeMillis()
                        if (now - lastEmitAt >= PROGRESS_INTERVAL_MS || bytesRead - lastEmitBytes >= PROGRESS_MIN_BYTES) {
                            lastEmitAt = now
                            lastEmitBytes = bytesRead
                            onProgress(PdfDownloadProgress(bytesRead, totalBytes, PdfDownloadProgress.Phase.DOWNLOADING))
                        }
                    }
                    out.flush()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: PdfDownloadError) {
            throw e
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            val msg = e.message.orEmpty().lowercase()
            if ("no space" in msg || "enospc" in msg) throw PdfDownloadError.StorageFull
            throw PdfDownloadError.Network
        }

        if (bytesRead == 0L) throw PdfDownloadError.NotPdf
        onProgress(PdfDownloadProgress(bytesRead, totalBytes, PdfDownloadProgress.Phase.VALIDATING))
        return bytesRead
    }

    private fun readBoundedText(body: ResponseBody, maxBytes: Int): String {
        val stream = body.byteStream()
        val buf = ByteArray(8 * 1024)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun hasPdfSignature(file: File): Boolean {
        if (!file.isFile || file.length() < PDF_MAGIC.size) return false
        val head = ByteArray(minOf(SIGNATURE_WINDOW_BYTES, file.length().toInt()))
        file.inputStream().use { input ->
            var off = 0
            while (off < head.size) {
                val n = input.read(head, off, head.size - off)
                if (n <= 0) break
                off += n
            }
            return indexOf(head, off, PDF_MAGIC) >= 0
        }
    }

    private fun indexOf(haystack: ByteArray, length: Int, needle: ByteArray): Int {
        val last = length - needle.size
        outer@ for (i in 0..last) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun looksLikeHtml(text: String): Boolean {
        val t = text.trimStart().lowercase()
        return t.startsWith("<!doctype html") || t.startsWith("<html") || t.startsWith("<head") || t.startsWith("<body")
    }

    /** Per-download in-memory CookieJar so cloud-storage confirmation cookies stay isolated. */
    private class InMemoryCookieJar : CookieJar {
        private val store = ArrayList<Cookie>()

        @Synchronized
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val now = System.currentTimeMillis()
            store.removeAll { it.expiresAt < now }
            for (cookie in cookies) {
                store.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                if (cookie.expiresAt >= now) store += cookie
            }
        }

        @Synchronized
        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            store.removeAll { it.expiresAt < now }
            return store.filter { it.matches(url) }
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 500L * 1024L * 1024L
        private const val STORAGE_MARGIN_BYTES = 32L * 1024L * 1024L
        private const val MAX_REDIRECTS = 10
        private const val MAX_DRIVE_CONFIRMS = 2
        private const val MAX_TOTAL_STEPS = MAX_REDIRECTS + MAX_DRIVE_CONFIRMS + 2
        private const val MAX_HTML_BYTES = 256 * 1024
        private const val SIGNATURE_WINDOW_BYTES = 1024
        private const val BUFFER_SIZE = 32 * 1024
        private const val PROGRESS_INTERVAL_MS = 100L
        private const val PROGRESS_MIN_BYTES = 64L * 1024L
        private const val USER_AGENT = "Panelglass/0.9.3"
        private val PDF_MAGIC = byteArrayOf('%'.code.toByte(), 'P'.code.toByte(), 'D'.code.toByte(), 'F'.code.toByte(), '-'.code.toByte())
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
