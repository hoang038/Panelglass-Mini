package com.smnexstudio.panelglass.core.data.read

import com.smnexstudio.panelglass.core.model.WebUrl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** Recognized hosting provider for a PDF URL. */
enum class PdfSource {
    DIRECT,
    GOOGLE_DRIVE,
    GOOGLE_DRIVE_FOLDER,
    GOOGLE_DOCS,
    DROPBOX,
    ONEDRIVE,
    GITHUB,
    GITLAB,
}

/** Failures thrown while resolving or downloading a PDF from a URL. */
sealed class PdfDownloadError : Exception() {
    data object InvalidUrl : PdfDownloadError()
    data object FolderNotSupported : PdfDownloadError()
    data object AccessDenied : PdfDownloadError()
    data object NotFound : PdfDownloadError()
    data object QuotaExceeded : PdfDownloadError()
    data class TooLarge(val maxBytes: Long) : PdfDownloadError()
    data object NotPdf : PdfDownloadError()
    data object StorageFull : PdfDownloadError()
    data object InsecureRedirect : PdfDownloadError()
    data class HttpError(val code: Int) : PdfDownloadError()
    data object Network : PdfDownloadError()
}

/** Normalized public Google Drive folder identifier. */
data class DriveFolderRef(
    val id: String,
    val resourceKey: String? = null,
)

/** Normalized HTTPS URL ready to be fetched by [PdfDownloader]. */
data class ResolvedPdfUrl(
    val url: String,
    val source: PdfSource,
    val originalUrl: String,
)

/**
 * Pure URL normalization, cloud-storage share-link conversion, HTML interstitial detection,
 * and filename sanitization for PDF downloads.
 */
object PdfUrlResolver {
    private const val MAX_TITLE_LEN = 120

    private val DRIVE_ID_REGEX = Regex("^[A-Za-z0-9_-]{5,}$")
    private val DRIVE_FILE_PATH_REGEX = Regex("^/(?:u/\\d+/)?file/d/([A-Za-z0-9_-]{5,})(?:/.*)?$")
    private val DRIVE_FOLDER_PATH_REGEX = Regex("^/(?:drive/(?:u/\\d+/)?|u/\\d+/)?folders/([A-Za-z0-9_-]{5,})(?:/.*)?$")
    private val DOCS_EXPORT_REGEX = Regex("^/(document|presentation|spreadsheets)/(?:u/\\d+/)?d/([A-Za-z0-9_-]{5,})(?:/.*)?$")
    private val GITHUB_BLOB_REGEX = Regex("^/([^/]+)/([^/]+)/blob/(.+)$")

    private val FORM_REGEX = Regex("<form\\b([^>]*)>(.*?)</form>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val INPUT_REGEX = Regex("<input\\b([^>]*)>", RegexOption.IGNORE_CASE)
    private val ATTR_REGEX = Regex("""([A-Za-z_:][A-Za-z0-9_.:-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""")
    private val CONFIRM_ANCHOR_REGEX = Regex("""<a\b[^>]*\bhref\s*=\s*(?:"([^"]*confirm=[^"]*)"|'([^']*confirm=[^']*)')""", RegexOption.IGNORE_CASE)
    private val RFC5987_FILENAME_REGEX = Regex("""filename\*\s*=\s*utf-8'[^']*'([^;\r\n]+)""", RegexOption.IGNORE_CASE)
    private val QUOTED_FILENAME_REGEX = Regex("""filename\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    private val UNQUOTED_FILENAME_REGEX = Regex("""filename\s*=\s*([^;\s"]+)""", RegexOption.IGNORE_CASE)
    private val NUMERIC_ENTITY_REGEX = Regex("&#(x?[0-9a-fA-F]+);")

    private val GENERIC_PATH_SEGMENTS = setOf(
        "download", "uc", "view", "preview", "edit", "export", "content",
        "file", "redir", "view.aspx", "pdf", "open", "index",
    )

    private val QUOTA_MARKERS = listOf(
        "too many users have viewed or downloaded",
        "quota exceeded",
        "download quota exceeded",
    )

    private val ACCESS_DENIED_MARKERS = listOf(
        "you need access",
        "request access",
        "sign in - google accounts",
        "sign in to continue",
        "accounts.google.com/servicelogin",
        "access denied",
    )

    private val LOGIN_HOSTS = listOf(
        "accounts.google.com",
        "login.microsoftonline.com",
        "login.live.com",
        "login.windows.net",
    )

    /** Resolves user-entered URL into a direct HTTPS download URL, or returns a typed [PdfDownloadError]. */
    fun resolve(rawInput: String): Result<ResolvedPdfUrl> {
        val https = WebUrl.https(rawInput) ?: return Result.failure(PdfDownloadError.InvalidUrl)
        val parsed = https.toHttpUrlOrNull() ?: return Result.failure(PdfDownloadError.InvalidUrl)
        val host = parsed.host.lowercase()
        if (host.isBlank() || '.' !in host || host.startsWith('.') || host.endsWith('.')) {
            return Result.failure(PdfDownloadError.InvalidUrl)
        }
        val path = parsed.encodedPath

        return when {
            isGoogleDriveHost(host) -> resolveGoogleDrive(parsed, https)
            host == "docs.google.com" -> resolveGoogleDocs(parsed, https)
            host == "dropbox.com" || host == "www.dropbox.com" -> resolveDropbox(parsed, https)
            host == "dl.dropboxusercontent.com" -> Result.success(ResolvedPdfUrl(parsed.toString(), PdfSource.DROPBOX, https))
            host == "1drv.ms" -> {
                if (path.startsWith("/f/")) Result.failure(PdfDownloadError.FolderNotSupported)
                else Result.success(ResolvedPdfUrl(parsed.toString(), PdfSource.ONEDRIVE, https))
            }
            isOneDriveHost(host) -> resolveOneDrive(parsed, https)
            host == "github.com" -> resolveGitHub(parsed, https)
            host == "raw.githubusercontent.com" -> Result.success(ResolvedPdfUrl(parsed.toString(), PdfSource.GITHUB, https))
            host == "gitlab.com" -> resolveGitLab(parsed, https)
            else -> Result.success(ResolvedPdfUrl(parsed.toString(), PdfSource.DIRECT, https))
        }
    }

    /** Lightweight provider detection for live UI hints; returns null when the URL is invalid. */
    fun detectSource(rawInput: String): PdfSource? {
        if (parseGoogleDriveFolder(rawInput) != null) return PdfSource.GOOGLE_DRIVE_FOLDER
        return resolve(rawInput).getOrNull()?.source
    }

    /** Extracts a Google Drive folder ID and optional `resourcekey` from a folder or embeddedfolderview URL. */
    fun parseGoogleDriveFolder(rawInput: String): DriveFolderRef? {
        val https = WebUrl.https(rawInput) ?: return null
        val parsed = https.toHttpUrlOrNull() ?: return null
        if (parsed.host.lowercase() != "drive.google.com") return null
        val path = parsed.encodedPath
        val folderId = DRIVE_FOLDER_PATH_REGEX.find(path)?.groupValues?.get(1)
            ?: if (path.equals("/embeddedfolderview", ignoreCase = true)) {
                parsed.queryParameter("id")?.takeIf { DRIVE_ID_REGEX.matches(it) }
            } else {
                null
            }
            ?: return null
        val rk = parsed.queryParameter("resourcekey")?.takeIf { it.isNotBlank() }
        return DriveFolderRef(id = folderId, resourceKey = rk)
    }

    /** Public HTML folder listing endpoint for [ref]. */
    fun googleDriveEmbeddedFolderUrl(ref: DriveFolderRef): HttpUrl {
        val builder = HttpUrl.Builder()
            .scheme("https")
            .host("drive.google.com")
            .addPathSegment("embeddedfolderview")
            .addQueryParameter("id", ref.id)
            .fragment("list")
        ref.resourceKey?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("resourcekey", it)
        }
        return builder.build()
    }

    /** Browser-friendly view URL for opening a quota-limited or login-walled Drive file externally. */
    fun googleDriveFileViewUrl(fileId: String, resourceKey: String? = null): String {
        val builder = HttpUrl.Builder()
            .scheme("https")
            .host("drive.google.com")
            .addPathSegment("file")
            .addPathSegment("d")
            .addPathSegment(fileId)
            .addPathSegment("view")
        resourceKey?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("resourcekey", it)
        }
        return builder.build().toString()
    }

    fun isGoogleDriveHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "drive.google.com" || h == "drive.usercontent.google.com"
    }

    fun isOneDriveHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "onedrive.live.com" || h == "1drv.ms" || h == "sharepoint.com" || h.endsWith(".sharepoint.com")
    }

    fun isLoginRedirectUrl(url: HttpUrl): Boolean {
        val host = url.host.lowercase()
        if (host in LOGIN_HOSTS) return true
        if ((host == "dropbox.com" || host == "www.dropbox.com") && url.encodedPath.startsWith("/login")) return true
        return false
    }

    /** Returns a copy of [url] with `download=1` appended, or null if it already has `download=1`. */
    fun appendOneDriveDownload(url: HttpUrl): HttpUrl? {
        if (url.queryParameter("download") == "1") return null
        return url.newBuilder().setQueryParameter("download", "1").build()
    }

    /** Extracts a Google Drive confirmation URL from a virus-scan HTML interstitial. */
    fun parseGoogleDriveConfirmUrl(html: String, baseUrl: HttpUrl): HttpUrl? {
        for (match in FORM_REGEX.findAll(html)) {
            val attrs = parseAttrs(match.groupValues[1])
            val id = attrs["id"]?.lowercase()
            val action = attrs["action"]?.let(::unescapeHtml) ?: continue
            val isDownloadForm = id == "download-form" ||
                action.contains("drive.usercontent.google.com/download", ignoreCase = true) ||
                action.contains("/uc?", ignoreCase = true) ||
                action.endsWith("/uc", ignoreCase = true)
            if (!isDownloadForm) continue

            val target = baseUrl.resolve(action) ?: continue
            val builder = target.newBuilder()
            val body = match.groupValues[2]
            for (input in INPUT_REGEX.findAll(body)) {
                val inputAttrs = parseAttrs(input.groupValues[1])
                val name = inputAttrs["name"]?.takeIf { it.isNotEmpty() } ?: continue
                val value = inputAttrs["value"]?.let(::unescapeHtml).orEmpty()
                builder.setQueryParameter(name, value)
            }
            return builder.build()
        }

        val anchor = CONFIRM_ANCHOR_REGEX.find(html) ?: return null
        val href = (anchor.groupValues[1].ifEmpty { anchor.groupValues[2] }).let(::unescapeHtml)
        return baseUrl.resolve(href)
    }

    fun isQuotaExceededHtml(html: String): Boolean {
        val lower = html.lowercase()
        return QUOTA_MARKERS.any { it in lower }
    }

    fun isAccessDeniedHtml(html: String): Boolean {
        val lower = html.lowercase()
        return ACCESS_DENIED_MARKERS.any { it in lower }
    }

    /** Extracts and sanitizes a document title from an HTTP `Content-Disposition` header. */
    fun titleFromHeader(contentDisposition: String?): String? {
        if (contentDisposition.isNullOrBlank()) return null
        val raw = RFC5987_FILENAME_REGEX.find(contentDisposition)?.groupValues?.get(1)?.trim()?.trim('"')
            ?.let(::decodePercent)
            ?: QUOTED_FILENAME_REGEX.find(contentDisposition)?.groupValues?.get(1)?.let(::decodePercent)
            ?: UNQUOTED_FILENAME_REGEX.find(contentDisposition)?.groupValues?.get(1)?.let(::decodePercent)
            ?: return null
        return sanitizeTitleOrNull(raw)
    }

    /** Extracts a fallback document title from the last non-generic segment of [url]. */
    fun titleFromUrl(url: HttpUrl): String? {
        val last = url.pathSegments.lastOrNull { it.isNotBlank() } ?: return null
        if (last.lowercase() in GENERIC_PATH_SEGMENTS) return null
        return sanitizeTitleOrNull(last)
    }

    /** Cleans a filename or user-supplied title for display and safe storage. */
    fun sanitizeTitle(raw: String): String = sanitizeTitleOrNull(raw) ?: "Document"

    private fun sanitizeTitleOrNull(raw: String): String? {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = buildString(base.length) {
            for (ch in base) {
                when {
                    ch.code < 0x20 || ch.code == 0x7F -> Unit
                    ch in ":*?\"<>|" -> append(' ')
                    else -> append(ch)
                }
            }
        }.trim()
            .let { if (it.endsWith(".pdf", ignoreCase = true)) it.dropLast(4) else it }
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_TITLE_LEN)
            .trim()
        return cleaned.ifBlank { null }
    }

    private fun resolveGoogleDrive(parsed: HttpUrl, original: String): Result<ResolvedPdfUrl> {
        val path = parsed.encodedPath
        if (path.contains("/folders/", ignoreCase = true)) {
            return Result.failure(PdfDownloadError.FolderNotSupported)
        }
        val fileId = DRIVE_FILE_PATH_REGEX.find(path)?.groupValues?.get(1)
            ?: parsed.queryParameter("id")?.takeIf { DRIVE_ID_REGEX.matches(it) }
            ?: return Result.failure(PdfDownloadError.InvalidUrl)

        val builder = HttpUrl.Builder()
            .scheme("https")
            .host("drive.usercontent.google.com")
            .addPathSegment("download")
            .addQueryParameter("id", fileId)
            .addQueryParameter("export", "download")
            .addQueryParameter("confirm", "t")
        parsed.queryParameter("resourcekey")?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("resourcekey", it)
        }
        return Result.success(ResolvedPdfUrl(builder.build().toString(), PdfSource.GOOGLE_DRIVE, original))
    }

    private fun resolveGoogleDocs(parsed: HttpUrl, original: String): Result<ResolvedPdfUrl> {
        val match = DOCS_EXPORT_REGEX.find(parsed.encodedPath)
            ?: return Result.success(ResolvedPdfUrl(parsed.toString(), PdfSource.GOOGLE_DOCS, original))
        val kind = match.groupValues[1].lowercase()
        val id = match.groupValues[2]
        val builder = HttpUrl.Builder()
            .scheme("https")
            .host("docs.google.com")
            .addPathSegment(kind)
            .addPathSegment("d")
            .addPathSegment(id)
            .addPathSegment("export")
        if (kind == "presentation") {
            builder.addPathSegment("pdf")
        } else {
            builder.addQueryParameter("format", "pdf")
        }
        parsed.queryParameter("resourcekey")?.takeIf { it.isNotBlank() }?.let {
            builder.addQueryParameter("resourcekey", it)
        }
        return Result.success(ResolvedPdfUrl(builder.build().toString(), PdfSource.GOOGLE_DOCS, original))
    }

    private fun resolveDropbox(parsed: HttpUrl, original: String): Result<ResolvedPdfUrl> {
        val path = parsed.encodedPath
        if (path.startsWith("/scl/fo/") || path.startsWith("/sh/")) {
            return Result.failure(PdfDownloadError.FolderNotSupported)
        }
        val direct = parsed.newBuilder()
            .removeAllQueryParameters("raw")
            .setQueryParameter("dl", "1")
            .build()
        return Result.success(ResolvedPdfUrl(direct.toString(), PdfSource.DROPBOX, original))
    }

    private fun resolveOneDrive(parsed: HttpUrl, original: String): Result<ResolvedPdfUrl> {
        val host = parsed.host.lowercase()
        val path = parsed.encodedPath
        if ((host == "sharepoint.com" || host.endsWith(".sharepoint.com")) && path.contains("/:f:/", ignoreCase = true)) {
            return Result.failure(PdfDownloadError.FolderNotSupported)
        }
        val shouldAppend = (host == "sharepoint.com" || host.endsWith(".sharepoint.com")) ||
            parsed.queryParameter("resid") != null ||
            parsed.queryParameter("id") != null
        val target = if (shouldAppend) appendOneDriveDownload(parsed) ?: parsed else parsed
        return Result.success(ResolvedPdfUrl(target.toString(), PdfSource.ONEDRIVE, original))
    }

    private fun resolveGitHub(parsed: HttpUrl, original: String): Result<ResolvedPdfUrl> {
        val match = GITHUB_BLOB_REGEX.find(parsed.encodedPath)
        if (match != null) {
            val rawUrl = "https://raw.githubusercontent.com/${match.groupValues[1]}/${match.groupValues[2]}/${match.groupValues[3]}"
            return Result.success(ResolvedPdfUrl(rawUrl, PdfSource.GITHUB, original))
        }
        return Result.success(ResolvedPdfUrl(parsed.toString(), PdfSource.GITHUB, original))
    }

    private fun resolveGitLab(parsed: HttpUrl, original: String): Result<ResolvedPdfUrl> {
        val path = parsed.encodedPath
        if ("/-/blob/" in path) {
            val rawPath = path.replaceFirst("/-/blob/", "/-/raw/")
            val rawUrl = parsed.newBuilder().encodedPath(rawPath).build()
            return Result.success(ResolvedPdfUrl(rawUrl.toString(), PdfSource.GITLAB, original))
        }
        return Result.success(ResolvedPdfUrl(parsed.toString(), PdfSource.GITLAB, original))
    }

    private fun parseAttrs(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (m in ATTR_REGEX.findAll(raw)) {
            val key = m.groupValues[1].lowercase()
            val value = m.groupValues[2].ifEmpty { m.groupValues[3].ifEmpty { m.groupValues[4] } }
            map[key] = value
        }
        return map
    }

    internal fun unescapeHtml(raw: String): String {
        val basic = raw
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
        return NUMERIC_ENTITY_REGEX.replace(basic) { m ->
            val token = m.groupValues[1]
            val code = if (token.startsWith("x", ignoreCase = true)) {
                token.substring(1).toIntOrNull(16)
            } else {
                token.toIntOrNull(10)
            }
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
        }
    }

    private fun decodePercent(raw: String): String = runCatching {
        URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8.name())
    }.getOrDefault(raw)
}
