package com.smnexstudio.panelglass.feature.read

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smnexstudio.panelglass.core.data.db.PanelglassDb
import com.smnexstudio.panelglass.core.data.read.DriveEntryKind
import com.smnexstudio.panelglass.core.data.read.DriveFolderEntry
import com.smnexstudio.panelglass.core.data.read.DriveFolderListing
import com.smnexstudio.panelglass.core.data.read.DriveFolderRef
import com.smnexstudio.panelglass.core.data.read.PdfDownloadError
import com.smnexstudio.panelglass.core.data.read.PdfDownloadProgress
import com.smnexstudio.panelglass.core.data.read.PdfSource
import com.smnexstudio.panelglass.core.data.read.ReadFiles
import com.smnexstudio.panelglass.core.data.repo.ReadRepository
import com.smnexstudio.panelglass.core.model.PdfDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ReadLibraryUrlImportTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var db: PanelglassDb
    private lateinit var tempDir: File
    private lateinit var repo: ReadRepository

    @Before fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PanelglassDb::class.java)
            .allowMainThreadQueries()
            .build()
        tempDir = Files.createTempDirectory("read-vm-test").toFile()
        repo = ReadRepository(db, ReadFiles(tempDir))
    }

    @After fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test fun detectsSourceAndBlocksInvalidAndFolderUrlsWithoutCallingImporter() = runTest {
        var calls = 0
        val importer = fakeImporter { _, _, _ -> calls++; sampleDoc(1L) }
        val vm = ReadLibraryViewModel(repo, importer)
        advanceUntilIdle()

        vm.openUrlDialog()
        assertTrue(vm.urlImport.value.open)

        vm.updateUrlInput("https://drive.google.com/file/d/1AbCdEfGhIjKlMnOp/view")
        assertEquals(PdfSource.GOOGLE_DRIVE, vm.urlImport.value.detectedSource)

        vm.updateUrlInput("https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOp")
        assertEquals(PdfSource.GOOGLE_DRIVE_FOLDER, vm.urlImport.value.detectedSource)

        vm.updateUrlInput("file:///sdcard/secret.pdf")
        vm.submitUrlDownload {}
        advanceUntilIdle()
        assertEquals(0, calls)
        assertTrue(vm.urlImport.value.error is PdfDownloadError.InvalidUrl)
    }

    @Test fun opensFolderNavigatesSubfoldersAndDownloadsBatchContinuingPastQuotaErrors() = runTest {
        val rootListing = DriveFolderListing(
            id = "1RootFolderId1",
            title = "6 - Stone Ocean",
            entries = listOf(
                DriveFolderEntry("1SubFolderId1", "Bonus", DriveEntryKind.FOLDER, "https://drive.google.com/drive/folders/1SubFolderId1"),
                DriveFolderEntry("1Vol1Id12345", "Vol 1.pdf", DriveEntryKind.PDF, "https://drive.google.com/file/d/1Vol1Id12345/view"),
                DriveFolderEntry("1Vol2Id12345", "Vol 2.pdf", DriveEntryKind.PDF, "https://drive.google.com/file/d/1Vol2Id12345/view"),
            ),
        )
        val subListing = DriveFolderListing(
            id = "1SubFolderId1",
            title = "Bonus",
            entries = listOf(
                DriveFolderEntry("1ExtraId1234", "Extra.pdf", DriveEntryKind.PDF, "https://drive.google.com/file/d/1ExtraId1234/view"),
            ),
        )
        var failVol1 = true
        val attempted = mutableListOf<String>()
        val importer = fakeImporter(
            onUrl = { url, _, _ ->
                attempted += url
                if (failVol1 && url.contains("1Vol1Id12345")) throw PdfDownloadError.QuotaExceeded
                sampleDoc(if (url.contains("1Vol1Id12345")) 101L else 102L)
            },
            onList = { ref -> if (ref.id == "1SubFolderId1") subListing else rootListing },
        )
        val vm = ReadLibraryViewModel(repo, importer)
        advanceUntilIdle()

        vm.openUrlDialog()
        vm.updateUrlInput("https://drive.google.com/drive/folders/1RootFolderId1?sort=13&direction=a")
        vm.submitUrlDownload {}
        advanceUntilIdle()

        // URL dialog closed, folder dialog opened with default EMPTY selection.
        assertFalse(vm.urlImport.value.open)
        assertTrue(vm.folderState.value.open)
        assertEquals("6 - Stone Ocean", vm.folderState.value.listing?.title)
        assertTrue(vm.folderState.value.selectedIds.isEmpty())

        // Navigate into subfolder and back.
        vm.openSubfolder(rootListing.entries.first())
        advanceUntilIdle()
        assertEquals(2, vm.folderState.value.stack.size)
        assertEquals("Bonus", vm.folderState.value.listing?.title)
        vm.navigateFolderUp()
        advanceUntilIdle()
        assertEquals(1, vm.folderState.value.stack.size)
        assertEquals("6 - Stone Ocean", vm.folderState.value.listing?.title)

        // Select all PDFs (excludes subfolder) and run batch: Vol 1 fails Quota, Vol 2 still succeeds.
        vm.toggleSelectAllFolderPdfs()
        assertEquals(setOf("1Vol1Id12345", "1Vol2Id12345"), vm.folderState.value.selectedIds)
        vm.downloadSelectedFolderPdfs {}
        advanceUntilIdle()

        assertTrue(vm.folderState.value.itemStates["1Vol1Id12345"] is DriveItemDownloadState.Failed)
        assertEquals(
            PdfDownloadError.QuotaExceeded,
            (vm.folderState.value.itemStates["1Vol1Id12345"] as DriveItemDownloadState.Failed).error,
        )
        assertEquals(DriveItemDownloadState.Saved(102L), vm.folderState.value.itemStates["1Vol2Id12345"])

        // Retry failed only re-attempts Vol 1.
        failVol1 = false
        attempted.clear()
        vm.retryFailedFolderPdfs {}
        advanceUntilIdle()
        assertEquals(listOf("https://drive.google.com/file/d/1Vol1Id12345/view"), attempted)
        assertEquals(DriveItemDownloadState.Saved(101L), vm.folderState.value.itemStates["1Vol1Id12345"])
    }

    @Test fun singlePdfFolderBatchOpensDocumentAndCancelClearsQueuedStates() = runTest {
        val listing = DriveFolderListing(
            id = "1RootFolderId1",
            title = "Single",
            entries = listOf(
                DriveFolderEntry("1OneId123456", "One.pdf", DriveEntryKind.PDF, "https://drive.google.com/file/d/1OneId123456/view"),
            ),
        )
        var openedId: Long? = null
        val gate = CompletableDeferred<Unit>()
        var block = false
        val importer = fakeImporter(
            onUrl = { _, _, _ ->
                if (block) gate.await()
                sampleDoc(88L)
            },
            onList = { listing },
        )
        val vm = ReadLibraryViewModel(repo, importer)
        advanceUntilIdle()

        vm.openDriveFolder(DriveFolderRef("1RootFolderId1"))
        advanceUntilIdle()
        vm.toggleFolderItem("1OneId123456")
        vm.downloadSelectedFolderPdfs { openedId = it }
        advanceUntilIdle()
        assertEquals(88L, openedId)
        assertFalse(vm.folderState.value.open)

        block = true
        vm.openDriveFolder(DriveFolderRef("1RootFolderId1"))
        advanceUntilIdle()
        vm.toggleFolderItem("1OneId123456")
        vm.downloadSelectedFolderPdfs {}
        testDispatcher.scheduler.runCurrent()
        assertTrue(vm.folderState.value.batchRunning)
        vm.cancelFolderBatch()
        advanceUntilIdle()
        assertFalse(vm.folderState.value.batchRunning)
        assertTrue(vm.folderState.value.itemStates.isEmpty())
    }

    @Test fun downloadsReportsProgressClosesDialogAndOpensDocument() = runTest {
        var openedId: Long? = null
        val capturedArgs = mutableListOf<Pair<String, String?>>()
        val importer = fakeImporter { url, title, onProgress ->
            capturedArgs += url to title
            onProgress(PdfDownloadProgress(500L, 1_000L, PdfDownloadProgress.Phase.DOWNLOADING))
            sampleDoc(42L)
        }
        val vm = ReadLibraryViewModel(repo, importer)
        advanceUntilIdle()

        vm.openUrlDialog()
        vm.updateUrlInput("https://example.com/guide.pdf")
        vm.updateUrlTitle("  My Guide  ")
        vm.submitUrlDownload { openedId = it }
        advanceUntilIdle()

        assertEquals(listOf("https://example.com/guide.pdf" to "My Guide"), capturedArgs)
        assertEquals(42L, openedId)
        assertFalse(vm.urlImport.value.open)
        assertFalse(vm.urlImport.value.downloading)
        assertNull(vm.urlImport.value.error)
    }

    @Test fun failureKeepsDialogOpenWithUrlAndErrorForRetry() = runTest {
        val importer = fakeImporter { _, _, _ -> throw PdfDownloadError.AccessDenied }
        val vm = ReadLibraryViewModel(repo, importer)
        advanceUntilIdle()

        val url = "https://drive.google.com/file/d/1PrivateFileId123/view"
        vm.openUrlDialog()
        vm.updateUrlInput(url)
        vm.submitUrlDownload {}
        advanceUntilIdle()

        assertTrue(vm.urlImport.value.open)
        assertFalse(vm.urlImport.value.downloading)
        assertEquals(url, vm.urlImport.value.url)
        assertEquals(PdfDownloadError.AccessDenied, vm.urlImport.value.error)
    }

    @Test fun cancelStopsRunningDownloadAndKeepsDialogReady() = runTest {
        val gate = CompletableDeferred<Unit>()
        var cancelled = false
        val importer = fakeImporter { _, _, _ ->
            try {
                gate.await()
                sampleDoc(7L)
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        val vm = ReadLibraryViewModel(repo, importer)
        advanceUntilIdle()

        vm.openUrlDialog()
        vm.updateUrlInput("https://example.com/huge.pdf")
        vm.submitUrlDownload {}
        testDispatcher.scheduler.runCurrent()

        assertTrue(vm.urlImport.value.downloading)
        vm.cancelUrlDownload()
        advanceUntilIdle()

        assertTrue(cancelled)
        assertTrue(vm.urlImport.value.open)
        assertFalse(vm.urlImport.value.downloading)
        assertNull(vm.urlImport.value.progress)
        assertNull(vm.urlImport.value.error)
    }

    private fun fakeImporter(
        onList: suspend (DriveFolderRef) -> DriveFolderListing = { error("unused") },
        onUrl: suspend (String, String?, (PdfDownloadProgress) -> Unit) -> PdfDocument,
    ) = object : PdfImporter {
        override suspend fun import(uri: Uri): PdfDocument = error("unused")
        override suspend fun importFromUrl(
            rawUrl: String,
            customTitle: String?,
            onProgress: (PdfDownloadProgress) -> Unit,
        ): PdfDocument = onUrl(rawUrl, customTitle, onProgress)
        override suspend fun listGoogleDriveFolder(ref: DriveFolderRef): DriveFolderListing = onList(ref)
    }

    private fun sampleDoc(id: Long) = PdfDocument(
        id = id,
        title = "Sample",
        fileRelPath = "docs/abc/document.pdf",
        coverRelPath = null,
        pageCount = 5,
    )
}
