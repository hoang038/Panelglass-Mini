package com.smnexstudio.panelglass.core.data.read

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class PdfDownloaderTest {
    private lateinit var server: MockWebServer
    private lateinit var tempDir: File
    private val samplePdf = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n".toByteArray()

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        tempDir = Files.createTempDirectory("pdf-dl-test").toFile()
    }

    @After fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    /** Routes any https host to the local [MockWebServer] so no test touches the real internet. */
    private fun routingClient(): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request()
            val local = req.url.newBuilder().scheme("http").host(server.hostName).port(server.port).build()
            chain.proceed(req.newBuilder().url(local).header("X-Orig-Host", req.url.host).build())
        }
        .build()

    private fun downloader(
        enforceHttps: Boolean = false,
        maxBytes: Long = PdfDownloader.DEFAULT_MAX_BYTES,
        client: OkHttpClient = routingClient(),
    ) = PdfDownloader(client, enforceHttps = enforceHttps, maxBytes = maxBytes)

    @Test fun downloadsDirectPdfAndReportsProgressAndUtf8Title() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/octet-stream")
                .setHeader("Content-Disposition", "attachment; filename*=UTF-8''S%C3%A1ch%20m%E1%BB%9Bi.pdf")
                .setBody(Buffer().write(samplePdf))
        }
        val dest = File(tempDir, "document.pdf")
        val events = mutableListOf<PdfDownloadProgress>()
        val result = downloader().download("https://example.com/files/raw", dest) { events += it }

        assertEquals("Sách mới", result.suggestedTitle)
        assertEquals(PdfSource.DIRECT, result.source)
        assertEquals(samplePdf.size.toLong(), result.bytes)
        assertArrayEquals(samplePdf, dest.readBytes())
        assertTrue(events.any { it.phase == PdfDownloadProgress.Phase.CONNECTING })
        assertTrue(events.any { it.phase == PdfDownloadProgress.Phase.DOWNLOADING && it.bytesRead == samplePdf.size.toLong() })
        assertTrue(events.any { it.phase == PdfDownloadProgress.Phase.VALIDATING })
    }

    @Test fun acceptsPdfSignatureWithinFirst1024Bytes() = runBlocking {
        val prefixed = ByteArray(16) { '\n'.code.toByte() } + samplePdf
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(prefixed)))
        val dest = File(tempDir, "prefixed.pdf")
        val result = downloader().download("https://example.com/p.pdf", dest)
        assertEquals(prefixed.size.toLong(), result.bytes)
    }

    @Test fun followsRedirectsAndRejectsTooManyHops() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/start.pdf" -> MockResponse().setResponseCode(302).setHeader("Location", "/mid.pdf")
                "/mid.pdf" -> MockResponse().setResponseCode(303).setHeader("Location", "https://cdn.example.com/final.pdf")
                "/final.pdf" -> MockResponse().setResponseCode(200).setBody(Buffer().write(samplePdf))
                "/loop" -> MockResponse().setResponseCode(302).setHeader("Location", "/loop")
                else -> MockResponse().setResponseCode(404)
            }
        }
        val dest = File(tempDir, "redir.pdf")
        val ok = downloader().download("https://example.com/start.pdf", dest)
        assertEquals("final", ok.suggestedTitle)

        val loopDest = File(tempDir, "loop.pdf")
        val err = runCatching { downloader().download("https://example.com/loop", loopDest) }.exceptionOrNull()
        assertTrue(err is PdfDownloadError.Network)
        assertFalse(loopDest.exists())
    }

    @Test fun handlesGoogleDriveConfirmFormWithSessionCookie() = runBlocking {
        val receivedCookies = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path?.contains("confirm=t") == true && request.path?.contains("uuid=") != true) {
                    val html = """
                        <html><body>
                        <form id="download-form" action="https://drive.usercontent.google.com/download" method="get">
                          <input type="hidden" name="id" value="1FileId123456">
                          <input type="hidden" name="export" value="download">
                          <input type="hidden" name="confirm" value="t">
                          <input type="hidden" name="uuid" value="tok-42">
                        </form>
                        </body></html>
                    """.trimIndent()
                    return MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "text/html; charset=utf-8")
                        .setHeader("Set-Cookie", "download_warning=ok; Path=/; HttpOnly")
                        .setBody(html)
                }
                if (request.path?.contains("uuid=tok-42") == true) {
                    receivedCookies += request.getHeader("Cookie").orEmpty()
                    return MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "application/pdf")
                        .setHeader("Content-Disposition", "attachment; filename=\"DriveComic.pdf\"")
                        .setBody(Buffer().write(samplePdf))
                }
                return MockResponse().setResponseCode(404)
            }
        }
        val dest = File(tempDir, "drive.pdf")
        val res = downloader().download("https://drive.google.com/file/d/1FileId123456/view?usp=sharing", dest)
        assertEquals(PdfSource.GOOGLE_DRIVE, res.source)
        assertEquals("DriveComic", res.suggestedTitle)
        assertTrue(receivedCookies.single().contains("download_warning=ok"))
        assertArrayEquals(samplePdf, dest.readBytes())
    }

    @Test fun retriesOneDriveRedirectWithDownloadFlag() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/b/s!123" -> MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", "https://onedrive.live.com/view.aspx?resid=123")
                request.path == "/view.aspx?resid=123&download=1" -> MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Disposition", "attachment; filename=\"OneDriveBook.pdf\"")
                    .setBody(Buffer().write(samplePdf))
                request.path == "/view.aspx?resid=123" -> MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/html")
                    .setBody("<html><body>Viewer</body></html>")
                else -> MockResponse().setResponseCode(404)
            }
        }
        val dest = File(tempDir, "onedrive.pdf")
        val res = downloader().download("https://1drv.ms/b/s!123", dest)
        assertEquals(PdfSource.ONEDRIVE, res.source)
        assertEquals("OneDriveBook", res.suggestedTitle)
    }

    @Test fun mapsQuotaAuthNotFoundAndHttpErrors() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html")
                .setBody("<html>Too many users have viewed or downloaded this file recently.</html>"),
        )
        assertTrue(
            runCatching {
                downloader().download("https://drive.google.com/file/d/1QuotaFile123/view", File(tempDir, "q.pdf"))
            }.exceptionOrNull() is PdfDownloadError.QuotaExceeded,
        )

        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", "https://accounts.google.com/ServiceLogin?continue=x"),
        )
        assertTrue(
            runCatching {
                downloader().download("https://drive.google.com/file/d/1PrivFile123/view", File(tempDir, "a.pdf"))
            }.exceptionOrNull() is PdfDownloadError.AccessDenied,
        )

        server.enqueue(MockResponse().setResponseCode(403))
        assertTrue(
            runCatching { downloader().download("https://example.com/secret.pdf", File(tempDir, "f.pdf")) }
                .exceptionOrNull() is PdfDownloadError.AccessDenied,
        )

        server.enqueue(MockResponse().setResponseCode(404))
        assertTrue(
            runCatching { downloader().download("https://example.com/missing.pdf", File(tempDir, "m.pdf")) }
                .exceptionOrNull() is PdfDownloadError.NotFound,
        )

        server.enqueue(MockResponse().setResponseCode(502))
        val err502 = runCatching { downloader().download("https://example.com/bad.pdf", File(tempDir, "b.pdf")) }.exceptionOrNull()
        assertEquals(502, (err502 as PdfDownloadError.HttpError).code)
    }

    @Test fun rejectsNonPdfAndEmptyResponsesAndCleansFile() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/pdf").setBody("<html>not pdf</html>"))
        val htmlDest = File(tempDir, "html.pdf")
        assertTrue(runCatching { downloader().download("https://example.com/fake.pdf", htmlDest) }.exceptionOrNull() is PdfDownloadError.NotPdf)
        assertFalse(htmlDest.exists())

        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        val emptyDest = File(tempDir, "empty.pdf")
        assertTrue(runCatching { downloader().download("https://example.com/empty.pdf", emptyDest) }.exceptionOrNull() is PdfDownloadError.NotPdf)
        assertFalse(emptyDest.exists())
    }

    @Test fun enforcesMaxSizeBothUpfrontAndWhileStreaming() = runBlocking {
        val bigPayload = samplePdf + ByteArray(200) { 'x'.code.toByte() }
        val limit = 100L

        // Upfront via Content-Length
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(bigPayload)))
        val d1 = File(tempDir, "big1.pdf")
        val e1 = runCatching { downloader(maxBytes = limit).download("https://example.com/big1.pdf", d1) }.exceptionOrNull()
        assertTrue(e1 is PdfDownloadError.TooLarge)
        assertFalse(d1.exists())

        // Mid-stream via chunked transfer (no Content-Length)
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody(Buffer().write(bigPayload), 32))
        val d2 = File(tempDir, "big2.pdf")
        val e2 = runCatching { downloader(maxBytes = limit).download("https://example.com/big2.pdf", d2) }.exceptionOrNull()
        assertTrue(e2 is PdfDownloadError.TooLarge)
        assertFalse(d2.exists())
    }

    @Test fun enforcesHttpsOnRedirects() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://insecure.example.com/file.pdf"))
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).addInterceptor { chain ->
            // Rewrite only the initial HTTPS request; let the redirect target retain http:// so enforceHttps sees it.
            val req = chain.request()
            if (req.url.host == "example.com") {
                val local = req.url.newBuilder().scheme("http").host(server.hostName).port(server.port).build()
                chain.proceed(req.newBuilder().url(local).build())
            } else {
                chain.proceed(req)
            }
        }.build()
        val dest = File(tempDir, "insecure.pdf")
        val err = runCatching { downloader(enforceHttps = true, client = client).download("https://example.com/start.pdf", dest) }.exceptionOrNull()
        assertTrue(err is PdfDownloadError.InsecureRedirect)
        assertFalse(dest.exists())
    }

    @Test fun productionClientRejectsCleartextWithHttpsOnly() = runBlocking {
        val prod = PdfDownloader(OkHttpClient())
        val err = runCatching { prod.download(server.url("/x.pdf").toString(), File(tempDir, "x.pdf")) }.exceptionOrNull()
        // WebUrl.https upgrades http:// to https://; connecting to plain-HTTP MockWebServer fails TLS cleanly as Network error.
        assertTrue(err is PdfDownloadError.Network)
        assertEquals(0, server.requestCount)
    }

    @Test fun cancellationStopsDownloadAndCleansFile() = runBlocking {
        val started = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                started.incrementAndGet()
                return MockResponse()
                    .setResponseCode(200)
                    .setBody(Buffer().write(samplePdf))
                    .setBodyDelay(5, TimeUnit.SECONDS)
            }
        }
        val dest = File(tempDir, "cancel.pdf")
        var caughtCancel = false
        val job = launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                downloader().download("https://example.com/slow.pdf", dest)
            } catch (_: CancellationException) {
                caughtCancel = true
            }
        }
        var waited = 0
        while (started.get() == 0 && waited < 500) {
            kotlinx.coroutines.delay(10)
            waited++
        }
        assertTrue("Expected server request to start", started.get() > 0)
        job.cancel()
        job.join()
        assertTrue(caughtCancel)
        assertFalse(dest.exists())
    }

    @Test fun raisesDefaultCapTo500MbAndDetectsQuotaTitleWithCookie() = runBlocking {
        assertEquals(500L * 1024L * 1024L, PdfDownloader.DEFAULT_MAX_BYTES)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .setHeader("Set-Cookie", "NID=abc; Path=/; HttpOnly")
                .setBody("<!DOCTYPE html><html><head><title>Google Drive - Quota exceeded</title></head><body></body></html>"),
        )
        val dest = File(tempDir, "pli.pdf")
        val err = runCatching {
            downloader().download("https://drive.google.com/file/d/1jQZ40U0vNjsNgRI4DnM2q2x7q6VXqml6/view?pli=1", dest)
        }.exceptionOrNull()
        assertTrue(err is PdfDownloadError.QuotaExceeded)
        assertFalse(dest.exists())
    }
}
