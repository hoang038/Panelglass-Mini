package com.smnexstudio.panelglass.core.data.read

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class GoogleDriveFolderTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        server.shutdown()
    }

    private fun routingClient(): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request()
            val local = req.url.newBuilder().scheme("http").host(server.hostName).port(server.port).build()
            chain.proceed(req.newBuilder().url(local).build())
        }
        .build()

    @Test fun parsesRealEmbeddedFolderViewWithNaturalOrderAndHtmlEntities() {
        val html = """
            <!DOCTYPE html><html><head><title>6 - Stone Ocean</title></head>
            <body class="flip-embedded"><div class="flip-entries">
              <div class="flip-entry" id="entry-1Vol10Id12345">
                <div class="flip-entry-info"><a href="https://drive.google.com/file/d/1Vol10Id12345/view?usp=drive_web">
                  <div class="flip-entry-list-icon"><img src="https://drive-thirdparty.googleusercontent.com/16/type/application/pdf" alt=""/></div>
                  <div class="flip-entry-title">JoJo&#39;s Bizzare Adventure - Part 6 - Volume 10 - Awaken.pdf</div>
                </a></div>
                <div class="flip-entry-last-modified"><div>6/11/24</div></div>
              </div>
              <div class="flip-entry" id="entry-1NotesId12345">
                <div class="flip-entry-info"><a href="https://drive.google.com/file/d/1NotesId12345/view?usp=drive_web">
                  <div class="flip-entry-list-icon"><img src="https://drive-thirdparty.googleusercontent.com/16/type/text/plain" alt=""/></div>
                  <div class="flip-entry-title">README.txt</div>
                </a></div>
              </div>
              <div class="flip-entry" id="entry-1SubFolder123">
                <div class="flip-entry-info"><a href="https://drive.google.com/drive/folders/1SubFolder123?resourcekey=0-rk">
                  <div class="flip-entry-list-icon"><img src="https://drive-thirdparty.googleusercontent.com/16/type/application/vnd.google-apps.folder" alt=""/></div>
                  <div class="flip-entry-title">Bonus Chapters</div>
                </a></div>
              </div>
              <div class="flip-entry" id="entry-1Vol2Id123456">
                <div class="flip-entry-info"><a href="https://drive.google.com/file/d/1Vol2Id123456/view?usp=drive_web">
                  <div class="flip-entry-thumb"><img src="https://lh3.googleusercontent.com/x" alt="PDF"/></div>
                  <div class="flip-entry-title">JoJo&#39;s Bizzare Adventure - Part 6 - Volume 2 - Visitor.pdf</div>
                </a></div>
                <div class="flip-entry-last-modified"><div>6/10/24</div></div>
              </div>
              <div class="flip-entry" id="entry-1Vol1Id123456">
                <div class="flip-entry-info"><a href="https://drive.google.com/file/d/1Vol1Id123456/view?usp=drive_web">
                  <div class="flip-entry-list-icon"><img src="https://drive-thirdparty.googleusercontent.com/16/type/application/pdf" alt=""/></div>
                  <div class="flip-entry-title">JoJo&#39;s Bizzare Adventure - Part 6 - Volume 1 - Prisoner.pdf</div>
                </a></div>
              </div>
            </div></body></html>
        """.trimIndent()

        val listing = GoogleDriveFolderParser.parseListing(html, "181G9xWjxbne6R_khW2QFEYhtlP56YKYt")
        assertEquals("6 - Stone Ocean", listing.title)
        assertEquals(3, listing.pdfCount)
        assertEquals(5, listing.entries.size)

        // Subfolders first, then PDFs in natural order (1 -> 2 -> 10), then OTHER.
        assertEquals(DriveEntryKind.FOLDER, listing.entries[0].kind)
        assertEquals("Bonus Chapters", listing.entries[0].name)
        assertEquals("0-rk", listing.entries[0].resourceKey)

        assertEquals(DriveEntryKind.PDF, listing.entries[1].kind)
        assertEquals("JoJo's Bizzare Adventure - Part 6 - Volume 1 - Prisoner.pdf", listing.entries[1].name)

        assertEquals(DriveEntryKind.PDF, listing.entries[2].kind)
        assertEquals("6/10/24", listing.entries[2].lastModified)
        assertTrue(listing.entries[2].name.contains("Volume 2"))

        assertEquals(DriveEntryKind.PDF, listing.entries[3].kind)
        assertTrue(listing.entries[3].name.contains("Volume 10"))

        assertEquals(DriveEntryKind.OTHER, listing.entries[4].kind)
        assertEquals("README.txt", listing.entries[4].name)
    }

    @Test fun fetchesListingAndMapsErrorResponses() = runBlocking {
        val client = GoogleDriveFolderClient(routingClient(), enforceHttps = false)
        val ref = DriveFolderRef("1FolderId12345")

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<html><head><title>Comics</title></head><body class="flip-embedded"><div class="flip-entries"></div></body></html>""",
            ),
        )
        val empty = client.list(ref)
        assertEquals("Comics", empty.title)
        assertEquals(0, empty.entries.size)

        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "https://accounts.google.com/ServiceLogin"))
        assertTrue(runCatching { client.list(ref) }.exceptionOrNull() is PdfDownloadError.AccessDenied)

        server.enqueue(MockResponse().setResponseCode(404))
        assertTrue(runCatching { client.list(ref) }.exceptionOrNull() is PdfDownloadError.NotFound)

        server.enqueue(MockResponse().setResponseCode(429))
        assertTrue(runCatching { client.list(ref) }.exceptionOrNull() is PdfDownloadError.QuotaExceeded)

        server.enqueue(MockResponse().setResponseCode(200).setBody("<html><title>Sign in - Google Accounts</title></html>"))
        assertTrue(runCatching { client.list(ref) }.exceptionOrNull() is PdfDownloadError.AccessDenied)
    }

    @Test fun rejectsInsecureRedirectAndSupportsCancellation() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://insecure.example.com/list"))
        val strict = GoogleDriveFolderClient(routingClient(), enforceHttps = true)
        assertTrue(runCatching { strict.list(DriveFolderRef("1FolderId12345")) }.exceptionOrNull() is PdfDownloadError.InsecureRedirect)

        val started = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                started.incrementAndGet()
                return MockResponse().setResponseCode(200).setBody("<html><body class=\"flip-embedded\"></body></html>")
                    .setBodyDelay(5, TimeUnit.SECONDS)
            }
        }
        val client = GoogleDriveFolderClient(routingClient(), enforceHttps = false)
        var cancelled = false
        val job = launch(Dispatchers.IO) {
            try {
                client.list(DriveFolderRef("1SlowFolder123"))
            } catch (_: CancellationException) {
                cancelled = true
            }
        }
        var waited = 0
        while (started.get() == 0 && waited < 500) {
            delay(10)
            waited++
        }
        assertTrue(started.get() > 0)
        job.cancel()
        job.join()
        assertTrue(cancelled)
    }
}
