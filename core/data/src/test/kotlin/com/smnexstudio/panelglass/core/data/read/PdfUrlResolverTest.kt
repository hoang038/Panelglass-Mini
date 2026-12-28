package com.smnexstudio.panelglass.core.data.read

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PdfUrlResolverTest {

    @Test fun upgradesHttpAndAddsHttpsToBareHost() {
        val upgraded = PdfUrlResolver.resolve("http://example.com/books/sample.pdf").getOrThrow()
        assertEquals("https://example.com/books/sample.pdf", upgraded.url)
        assertEquals(PdfSource.DIRECT, upgraded.source)

        val bare = PdfUrlResolver.resolve("arxiv.org/pdf/2301.00001").getOrThrow()
        assertEquals("https://arxiv.org/pdf/2301.00001", bare.url)
        assertEquals(PdfSource.DIRECT, bare.source)
    }

    @Test fun rejectsInvalidAndNonHttpSchemes() {
        listOf(
            "",
            "   ",
            "not a url",
            "file:///sdcard/book.pdf",
            "content://com.android.providers.downloads/document/1",
            "javascript:alert(1)",
            "ftp://example.com/file.pdf",
            "data:application/pdf;base64,JVBERi0=",
            "https://",
        ).forEach { input ->
            val err = PdfUrlResolver.resolve(input).exceptionOrNull()
            assertTrue(err is PdfDownloadError.InvalidUrl, "Expected InvalidUrl for '$input', got $err")
        }
    }

    @Test fun resolvesGoogleDriveSharingUrls() {
        val id = "1AbCdEfGhIjKlMnOpQrStUvWxYz0123"
        val expected = "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"

        listOf(
            "https://drive.google.com/file/d/$id/view?usp=sharing",
            "https://drive.google.com/file/d/$id/view?usp=drive_link",
            "https://drive.google.com/file/d/$id/preview",
            "https://drive.google.com/file/d/$id/edit",
            "https://drive.google.com/file/d/$id",
            "https://drive.google.com/u/0/file/d/$id/view",
            "https://drive.google.com/open?id=$id",
            "https://drive.google.com/uc?id=$id&export=download",
            "drive.google.com/file/d/$id/view",
            "https://drive.usercontent.google.com/download?id=$id&export=download",
        ).forEach { input ->
            val resolved = PdfUrlResolver.resolve(input).getOrThrow()
            assertEquals(PdfSource.GOOGLE_DRIVE, resolved.source, input)
            assertEquals(expected, resolved.url, input)
        }
    }

    @Test fun preservesGoogleDriveResourceKey() {
        val id = "1AbCdEfGhIjKlMnOpQrStUvWxYz0123"
        val resolved = PdfUrlResolver.resolve("https://drive.google.com/file/d/$id/view?resourcekey=0-AbcDEF_12").getOrThrow()
        assertEquals(
            "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t&resourcekey=0-AbcDEF_12",
            resolved.url,
        )
    }

    @Test fun resolvesGoogleDriveFileWithPliParam() {
        val url = "https://drive.google.com/file/d/1jQZ40U0vNjsNgRI4DnM2q2x7q6VXqml6/view?pli=1"
        val resolved = PdfUrlResolver.resolve(url).getOrThrow()
        assertEquals(PdfSource.GOOGLE_DRIVE, resolved.source)
        assertEquals(
            "https://drive.usercontent.google.com/download?id=1jQZ40U0vNjsNgRI4DnM2q2x7q6VXqml6&export=download&confirm=t",
            resolved.url,
        )
        assertEquals(PdfSource.GOOGLE_DRIVE, PdfUrlResolver.detectSource(url))
    }

    @Test fun parsesGoogleDriveFolderUrlsAndDetectsSource() {
        val folderUrl = "https://drive.google.com/drive/folders/181G9xWjxbne6R_khW2QFEYhtlP56YKYt?sort=13&direction=a"
        val ref = PdfUrlResolver.parseGoogleDriveFolder(folderUrl)!!
        assertEquals("181G9xWjxbne6R_khW2QFEYhtlP56YKYt", ref.id)
        assertNull(ref.resourceKey)
        assertEquals(PdfSource.GOOGLE_DRIVE_FOLDER, PdfUrlResolver.detectSource(folderUrl))
        assertEquals(
            "https://drive.google.com/embeddedfolderview?id=181G9xWjxbne6R_khW2QFEYhtlP56YKYt#list",
            PdfUrlResolver.googleDriveEmbeddedFolderUrl(ref).toString(),
        )

        val rkRef = PdfUrlResolver.parseGoogleDriveFolder(
            "https://drive.google.com/drive/u/0/folders/1FolderIdWithKey?resourcekey=0-xyz_99&usp=sharing",
        )!!
        assertEquals("1FolderIdWithKey", rkRef.id)
        assertEquals("0-xyz_99", rkRef.resourceKey)
        assertEquals(
            "https://drive.google.com/embeddedfolderview?id=1FolderIdWithKey&resourcekey=0-xyz_99#list",
            PdfUrlResolver.googleDriveEmbeddedFolderUrl(rkRef).toString(),
        )

        val embedRef = PdfUrlResolver.parseGoogleDriveFolder(
            "https://drive.google.com/embeddedfolderview?id=1EmbedFolderId123#list",
        )!!
        assertEquals("1EmbedFolderId123", embedRef.id)

        assertNull(PdfUrlResolver.parseGoogleDriveFolder("https://drive.google.com/file/d/1jQZ40U0vNjsNgRI4DnM2q2x7q6VXqml6/view?pli=1"))
        assertNull(PdfUrlResolver.parseGoogleDriveFolder("https://example.com/drive/folders/123456"))
    }

    @Test fun rejectsGoogleDriveFoldersAndMyDrivePages() {
        val folderErr = PdfUrlResolver.resolve("https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOp").exceptionOrNull()
        assertTrue(folderErr is PdfDownloadError.FolderNotSupported)

        val uFolderErr = PdfUrlResolver.resolve("https://drive.google.com/drive/u/1/folders/1AbCdEfGhIjKlMnOp").exceptionOrNull()
        assertTrue(uFolderErr is PdfDownloadError.FolderNotSupported)

        val homeErr = PdfUrlResolver.resolve("https://drive.google.com/drive/my-drive").exceptionOrNull()
        assertTrue(homeErr is PdfDownloadError.InvalidUrl)
    }

    @Test fun resolvesGoogleDocsSlidesSheetsToPdfExport() {
        val id = "1DocId_Example_12345"
        val doc = PdfUrlResolver.resolve("https://docs.google.com/document/d/$id/edit?usp=sharing").getOrThrow()
        assertEquals(PdfSource.GOOGLE_DOCS, doc.source)
        assertEquals("https://docs.google.com/document/d/$id/export?format=pdf", doc.url)

        val slide = PdfUrlResolver.resolve("https://docs.google.com/presentation/d/$id/edit").getOrThrow()
        assertEquals(PdfSource.GOOGLE_DOCS, slide.source)
        assertEquals("https://docs.google.com/presentation/d/$id/export/pdf", slide.url)

        val sheet = PdfUrlResolver.resolve("https://docs.google.com/spreadsheets/d/$id/edit?gid=0").getOrThrow()
        assertEquals(PdfSource.GOOGLE_DOCS, sheet.source)
        assertEquals("https://docs.google.com/spreadsheets/d/$id/export?format=pdf", sheet.url)
    }

    @Test fun resolvesDropboxFilesAndRejectsFolders() {
        val legacy = PdfUrlResolver.resolve("https://www.dropbox.com/s/abcdef123/chapter1.pdf?dl=0").getOrThrow()
        assertEquals(PdfSource.DROPBOX, legacy.source)
        assertEquals("https://www.dropbox.com/s/abcdef123/chapter1.pdf?dl=1", legacy.url)

        val scl = PdfUrlResolver.resolve("https://dropbox.com/scl/fi/id123/my_book.pdf?rlkey=xyz&st=abc&raw=1").getOrThrow()
        assertEquals(PdfSource.DROPBOX, scl.source)
        val sclUrl = scl.url.toHttpUrl()
        assertEquals("1", sclUrl.queryParameter("dl"))
        assertNull(sclUrl.queryParameter("raw"))
        assertEquals("xyz", sclUrl.queryParameter("rlkey"))
        assertEquals("abc", sclUrl.queryParameter("st"))

        val direct = PdfUrlResolver.resolve("https://dl.dropboxusercontent.com/scl/fi/id123/book.pdf?rlkey=xyz").getOrThrow()
        assertEquals(PdfSource.DROPBOX, direct.source)
        assertEquals("https://dl.dropboxusercontent.com/scl/fi/id123/book.pdf?rlkey=xyz", direct.url)

        assertTrue(
            PdfUrlResolver.resolve("https://www.dropbox.com/scl/fo/abc/folder?rlkey=xyz").exceptionOrNull()
                is PdfDownloadError.FolderNotSupported,
        )
        assertTrue(
            PdfUrlResolver.resolve("https://www.dropbox.com/sh/abc/folder?dl=0").exceptionOrNull()
                is PdfDownloadError.FolderNotSupported,
        )
    }

    @Test fun resolvesOneDriveAndSharePointAndRejectsFolders() {
        val od = PdfUrlResolver.resolve("https://onedrive.live.com/?cid=123&id=123!456&resid=123!456").getOrThrow()
        assertEquals(PdfSource.ONEDRIVE, od.source)
        assertEquals("1", od.url.toHttpUrl().queryParameter("download"))

        val sp = PdfUrlResolver.resolve("https://contoso-my.sharepoint.com/:b:/g/personal/user/Eabc123?e=xyz").getOrThrow()
        assertEquals(PdfSource.ONEDRIVE, sp.source)
        assertEquals("1", sp.url.toHttpUrl().queryParameter("download"))
        assertEquals("xyz", sp.url.toHttpUrl().queryParameter("e"))

        val short = PdfUrlResolver.resolve("https://1drv.ms/b/s!AbCdEfGh").getOrThrow()
        assertEquals(PdfSource.ONEDRIVE, short.source)
        assertEquals("https://1drv.ms/b/s!AbCdEfGh", short.url)

        assertTrue(
            PdfUrlResolver.resolve("https://contoso-my.sharepoint.com/:f:/g/personal/user/Efolder").exceptionOrNull()
                is PdfDownloadError.FolderNotSupported,
        )
        assertTrue(
            PdfUrlResolver.resolve("https://1drv.ms/f/s!FolderId").exceptionOrNull()
                is PdfDownloadError.FolderNotSupported,
        )
    }

    @Test fun resolvesGitHubAndGitLabBlobUrls() {
        val gh = PdfUrlResolver.resolve("https://github.com/org/repo/blob/main/docs/guide%20v1.pdf").getOrThrow()
        assertEquals(PdfSource.GITHUB, gh.source)
        assertEquals("https://raw.githubusercontent.com/org/repo/main/docs/guide%20v1.pdf", gh.url)

        val rel = PdfUrlResolver.resolve("https://github.com/org/repo/releases/download/v1.0/manual.pdf").getOrThrow()
        assertEquals(PdfSource.GITHUB, rel.source)
        assertEquals("https://github.com/org/repo/releases/download/v1.0/manual.pdf", rel.url)

        val gl = PdfUrlResolver.resolve("https://gitlab.com/group/project/-/blob/main/paper.pdf").getOrThrow()
        assertEquals(PdfSource.GITLAB, gl.source)
        assertEquals("https://gitlab.com/group/project/-/raw/main/paper.pdf", gl.url)
    }

    @Test fun parsesGoogleDriveVirusScanConfirmFormAndAnchor() {
        val base = "https://drive.usercontent.google.com/download?id=abc12345&export=download".toHttpUrl()
        val formHtml = """
            <html><body>
            <form action="https://drive.usercontent.google.com/download" id="download-form" method="get">
              <input type="hidden" name="id" value="abc12345">
              <input type="hidden" name="export" value="download">
              <input type="hidden" name="confirm" value="t">
              <input value="uuid-999&amp;v=1" name="uuid" type="hidden">
            </form>
            </body></html>
        """.trimIndent()
        val confirm = PdfUrlResolver.parseGoogleDriveConfirmUrl(formHtml, base)!!
        assertEquals("drive.usercontent.google.com", confirm.host)
        assertEquals("abc12345", confirm.queryParameter("id"))
        assertEquals("download", confirm.queryParameter("export"))
        assertEquals("t", confirm.queryParameter("confirm"))
        assertEquals("uuid-999&v=1", confirm.queryParameter("uuid"))

        val anchorHtml = """<a href="/uc?export=download&amp;confirm=XYZ1&amp;id=abc12345">Download anyway</a>"""
        val anchor = PdfUrlResolver.parseGoogleDriveConfirmUrl(anchorHtml, base)!!
        assertEquals("/uc", anchor.encodedPath)
        assertEquals("XYZ1", anchor.queryParameter("confirm"))
        assertEquals("abc12345", anchor.queryParameter("id"))

        assertNull(PdfUrlResolver.parseGoogleDriveConfirmUrl("<html><body>Nothing here</body></html>", base))
    }

    @Test fun detectsQuotaAndAccessDeniedHtml() {
        assertTrue(PdfUrlResolver.isQuotaExceededHtml("Sorry, too many users have viewed or downloaded this file recently."))
        assertTrue(PdfUrlResolver.isQuotaExceededHtml("Error: Download Quota exceeded for this file."))
        assertFalse(PdfUrlResolver.isQuotaExceededHtml("<html><body>Normal page</body></html>"))

        assertTrue(PdfUrlResolver.isAccessDeniedHtml("<div>You need access. Request access to open.</div>"))
        assertTrue(PdfUrlResolver.isAccessDeniedHtml("<title>Sign in - Google Accounts</title>"))
        assertFalse(PdfUrlResolver.isAccessDeniedHtml("<html><body>Welcome</body></html>"))
        assertTrue(PdfUrlResolver.isLoginRedirectUrl("https://accounts.google.com/ServiceLogin?continue=x".toHttpUrl()))
        assertTrue(PdfUrlResolver.isLoginRedirectUrl("https://login.microsoftonline.com/common/oauth2".toHttpUrl()))
        assertFalse(PdfUrlResolver.isLoginRedirectUrl("https://drive.usercontent.google.com/download?id=1".toHttpUrl()))
    }

    @Test fun extractsAndSanitizesTitlesFromHeaderAndUrl() {
        assertEquals(
            "Truyện tranh tập 1+2",
            PdfUrlResolver.titleFromHeader("attachment; filename=\"fallback.pdf\"; filename*=UTF-8''Truy%E1%BB%87n%20tranh%20t%E1%BA%ADp%201+2.pdf"),
        )
        assertEquals(
            "passwd",
            PdfUrlResolver.titleFromHeader("attachment; filename=\"../../etc/passwd.pdf\""),
        )
        assertEquals(
            "report 2026",
            PdfUrlResolver.titleFromHeader("attachment; filename=report%202026.PDF"),
        )
        assertEquals(
            "My Manga",
            PdfUrlResolver.titleFromUrl("https://www.dropbox.com/scl/fi/id123/My%20Manga.pdf?rlkey=x&dl=1".toHttpUrl()),
        )
        assertNull(PdfUrlResolver.titleFromUrl("https://drive.usercontent.google.com/download?id=12345".toHttpUrl()))
        assertNull(PdfUrlResolver.titleFromHeader(null))
        assertEquals("Document", PdfUrlResolver.sanitizeTitle("   .pdf  "))
        assertEquals("a".repeat(120), PdfUrlResolver.sanitizeTitle("a".repeat(200) + ".pdf"))
    }
}
