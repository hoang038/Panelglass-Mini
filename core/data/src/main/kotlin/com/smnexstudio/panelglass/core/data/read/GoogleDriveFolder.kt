package com.smnexstudio.panelglass.core.data.read

import com.smnexstudio.panelglass.core.data.di.HttpsOnly
import com.smnexstudio.panelglass.core.model.NaturalOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Type of entry listed inside a public Google Drive folder. */
enum class DriveEntryKind(internal val sortRank: Int) {
    FOLDER(0),
    PDF(1),
    OTHER(2),
}

/** One item returned by a public Google Drive folder listing. */
data class DriveFolderEntry(
    val id: String,
    val name: String,
    val kind: DriveEntryKind,
    val url: String,
    val lastModified: String? = null,
    val resourceKey: String? = null,
)

/** Parsed contents of a public Google Drive folder. */
data class DriveFolderListing(
    val id: String,
    val title: String,
    val entries: List<DriveFolderEntry>,
    val resourceKey: String? = null,
) {
    val pdfCount: Int get() = entries.count { it.kind == DriveEntryKind.PDF }
}

/** Parses Google Drive's public `embeddedfolderview` HTML into sorted [DriveFolderEntry] items. */
object GoogleDriveFolderParser {
    private val TITLE_REGEX = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ENTRY_MARKER_REGEX = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\bflip-entry\b[^"']*["'][^>]*\bid\s*=\s*["']entry-([A-Za-z0-9_-]{5,})["']""", RegexOption.IGNORE_CASE)
    private val ENTRY_MARKER_ALT_REGEX = Regex("""\bid\s*=\s*["']entry-([A-Za-z0-9_-]{5,})["']""", RegexOption.IGNORE_CASE)
    private val HREF_REGEX = Regex("""<a\b[^>]*\bhref\s*=\s*(?:"([^"]+)"|'([^']+)')""", RegexOption.IGNORE_CASE)
    private val ENTRY_TITLE_REGEX = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\bflip-entry-title\b[^"']*["'][^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val LAST_MOD_REGEX = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\bflip-entry-last-modified\b[^"']*["'][^>]*>\s*(?:<div[^>]*>)?([^<]*)""", RegexOption.IGNORE_CASE)
    private val TAG_STRIP_REGEX = Regex("<[^>]+>")

    fun parseListing(html: String, folderId: String, resourceKey: String? = null): DriveFolderListing {
        val rawTitle = TITLE_REGEX.find(html)?.groupValues?.get(1)
            ?.replace(TAG_STRIP_REGEX, "")
            ?.let(PdfUrlResolver::unescapeHtml)
            ?.trim()
            .orEmpty()
        val folderTitle = rawTitle.ifBlank { "Google Drive Folder" }

        val markers = ENTRY_MARKER_REGEX.findAll(html).toList().ifEmpty {
            ENTRY_MARKER_ALT_REGEX.findAll(html).toList()
        }

        val entries = ArrayList<DriveFolderEntry>(markers.size)
        val seenIds = HashSet<String>(markers.size)

        for (i in markers.indices) {
            val match = markers[i]
            val id = match.groupValues[1]
            if (!seenIds.add(id)) continue
            val start = match.range.first
            val end = if (i + 1 < markers.size) markers[i + 1].range.first else html.length
            val chunk = html.substring(start, end)

            val hrefMatch = HREF_REGEX.find(chunk)
            val rawHref = hrefMatch?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
                ?.let(PdfUrlResolver::unescapeHtml)
                ?.trim()
                .orEmpty()
            val entryResourceKey = rawHref.toHttpUrlOrNull()?.queryParameter("resourcekey")?.takeIf { it.isNotBlank() }

            val name = ENTRY_TITLE_REGEX.find(chunk)?.groupValues?.get(1)
                ?.replace(TAG_STRIP_REGEX, "")
                ?.let(PdfUrlResolver::unescapeHtml)
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                .orEmpty()
                .ifBlank { id }

            val lastModified = LAST_MOD_REGEX.find(chunk)?.groupValues?.get(1)
                ?.let(PdfUrlResolver::unescapeHtml)
                ?.trim()
                ?.ifBlank { null }

            val isFolder = rawHref.contains("/folders/", ignoreCase = true) ||
                chunk.contains("vnd.google-apps.folder", ignoreCase = true)
            val isPdf = !isFolder && (
                chunk.contains("type/application/pdf", ignoreCase = true) ||
                    chunk.contains("alt=\"PDF\"", ignoreCase = true) ||
                    chunk.contains("alt='PDF'", ignoreCase = true) ||
                    name.endsWith(".pdf", ignoreCase = true)
                )
            val kind = when {
                isFolder -> DriveEntryKind.FOLDER
                isPdf -> DriveEntryKind.PDF
                else -> DriveEntryKind.OTHER
            }

            val entryUrl = when {
                rawHref.startsWith("https://") -> rawHref
                kind == DriveEntryKind.FOLDER -> {
                    val b = HttpUrl.Builder()
                        .scheme("https")
                        .host("drive.google.com")
                        .addPathSegment("drive")
                        .addPathSegment("folders")
                        .addPathSegment(id)
                    entryResourceKey?.let { b.addQueryParameter("resourcekey", it) }
                    b.build().toString()
                }
                else -> PdfUrlResolver.googleDriveFileViewUrl(id, entryResourceKey)
            }

            entries += DriveFolderEntry(
                id = id,
                name = name,
                kind = kind,
                url = entryUrl,
                lastModified = lastModified,
                resourceKey = entryResourceKey,
            )
        }

        val sorted = entries.sortedWith(
            Comparator { a, b ->
                val rank = a.kind.sortRank.compareTo(b.kind.sortRank)
                if (rank != 0) rank else NaturalOrder.compare(a.name, b.name)
            },
        )
        return DriveFolderListing(
            id = folderId,
            title = folderTitle,
            entries = sorted,
            resourceKey = resourceKey,
        )
    }
}

/**
 * Fetches public Google Drive folder listings via `embeddedfolderview` over HTTPS.
 * Does not require an API key or account sign-in; private folders fail with [PdfDownloadError.AccessDenied].
 */
@Singleton
class GoogleDriveFolderClient internal constructor(
    private val client: OkHttpClient,
    private val enforceHttps: Boolean,
) {
    @Inject constructor(sharedOkHttp: OkHttpClient) : this(
        client = sharedOkHttp.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(HttpsOnly())
            .addNetworkInterceptor(HttpsOnly())
            .build(),
        enforceHttps = true,
    )

    suspend fun list(ref: DriveFolderRef): DriveFolderListing = withContext(Dispatchers.IO) {
        var currentUrl = PdfUrlResolver.googleDriveEmbeddedFolderUrl(ref)
        if (enforceHttps && !currentUrl.isHttps) throw PdfDownloadError.InsecureRedirect

        var redirects = 0
        var listing: DriveFolderListing? = null

        try {
            while (listing == null && redirects <= MAX_REDIRECTS) {
                currentCoroutineContext().ensureActive()
                val req = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.5")
                    .build()

                val call = client.newCall(req)
                val finished = AtomicBoolean(false)
                listing = coroutineScope {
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

                            val body = resp.body ?: throw PdfDownloadError.Network
                            val html = try {
                                readBoundedText(body, MAX_FOLDER_HTML_BYTES)
                            } catch (e: IOException) {
                                currentCoroutineContext().ensureActive()
                                throw PdfDownloadError.Network
                            }
                            if (PdfUrlResolver.isQuotaExceededHtml(html)) throw PdfDownloadError.QuotaExceeded
                            val hasEntriesContainer = html.contains("flip-entries", ignoreCase = true) ||
                                html.contains("flip-entry", ignoreCase = true)
                            if (!hasEntriesContainer && PdfUrlResolver.isAccessDeniedHtml(html)) {
                                throw PdfDownloadError.AccessDenied
                            }
                            if (!hasEntriesContainer && !html.contains("flip-embedded", ignoreCase = true)) {
                                throw PdfDownloadError.AccessDenied
                            }
                            GoogleDriveFolderParser.parseListing(html, ref.id, ref.resourceKey)
                        }
                    } finally {
                        finished.set(true)
                        cancelGuard.cancel()
                    }
                }
            }
            listing ?: throw PdfDownloadError.Network
        } catch (e: CancellationException) {
            throw e
        }
    }

    private fun readBoundedText(body: okhttp3.ResponseBody, maxBytes: Int): String {
        val stream = body.byteStream()
        val buf = ByteArray(8 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private companion object {
        const val MAX_REDIRECTS = 5
        const val MAX_FOLDER_HTML_BYTES = 2 * 1024 * 1024
        const val USER_AGENT = "Panelglass/0.9.3"
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
