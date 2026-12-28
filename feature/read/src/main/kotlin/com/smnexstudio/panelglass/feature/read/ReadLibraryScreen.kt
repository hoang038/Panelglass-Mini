package com.smnexstudio.panelglass.feature.read

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smnexstudio.panelglass.core.data.read.DriveEntryKind
import com.smnexstudio.panelglass.core.data.read.DriveFolderEntry
import com.smnexstudio.panelglass.core.data.read.DriveFolderListing
import com.smnexstudio.panelglass.core.data.read.DriveFolderRef
import com.smnexstudio.panelglass.core.data.read.PdfDownloadError
import com.smnexstudio.panelglass.core.data.read.PdfDownloadProgress
import com.smnexstudio.panelglass.core.data.read.PdfSource
import com.smnexstudio.panelglass.core.data.read.PdfUrlResolver
import com.smnexstudio.panelglass.core.data.repo.ReadRepository
import com.smnexstudio.panelglass.core.model.PdfDocument
import com.smnexstudio.panelglass.core.ui.Jakarta
import com.smnexstudio.panelglass.core.ui.LocalAppTheme
import com.smnexstudio.panelglass.core.ui.PrimaryPill
import com.smnexstudio.panelglass.core.ui.SearchField
import com.smnexstudio.panelglass.core.ui.TextAction
import com.smnexstudio.panelglass.core.ui.Tokens
import com.smnexstudio.panelglass.core.ui.themeBackground
import com.smnexstudio.panelglass.core.ui.widthClass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import com.smnexstudio.panelglass.core.ui.R as UiR

data class UrlImportState(
    val open: Boolean = false,
    val url: String = "",
    val title: String = "",
    val detectedSource: PdfSource? = null,
    val downloading: Boolean = false,
    val progress: PdfDownloadProgress? = null,
    val error: Exception? = null,
)

sealed interface DriveItemDownloadState {
    data object Queued : DriveItemDownloadState
    data class Downloading(val progress: PdfDownloadProgress?) : DriveItemDownloadState
    data class Saved(val docId: Long) : DriveItemDownloadState
    data class Failed(val error: Exception) : DriveItemDownloadState
}

data class DriveFolderUiState(
    val open: Boolean = false,
    val stack: List<DriveFolderRef> = emptyList(),
    val listing: DriveFolderListing? = null,
    val loading: Boolean = false,
    val loadError: Exception? = null,
    val selectedIds: Set<String> = emptySet(),
    val itemStates: Map<String, DriveItemDownloadState> = emptyMap(),
    val batchRunning: Boolean = false,
    val batchTotal: Int = 0,
) {
    val currentFolderUrl: String?
        get() = stack.lastOrNull()?.let { ref ->
            val rk = ref.resourceKey?.takeIf { it.isNotBlank() }?.let { "?resourcekey=$it" }.orEmpty()
            "https://drive.google.com/drive/folders/${ref.id}$rk"
        }
}

@HiltViewModel
class ReadLibraryViewModel internal constructor(
    private val repo: ReadRepository,
    private val importer: PdfImporter,
) : ViewModel() {
    @Inject constructor(
        repo: ReadRepository,
        store: PdfDocumentStore,
    ) : this(repo, store as PdfImporter)

    val query = MutableStateFlow("")
    val importing = MutableStateFlow(false)
    val error = MutableStateFlow<PdfImportError?>(null)
    val urlImport = MutableStateFlow(UrlImportState())
    val folderState = MutableStateFlow(DriveFolderUiState())
    private var urlJob: Job? = null
    private var folderJob: Job? = null

    private val all: StateFlow<List<PdfDocument>> = repo.documents
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val documents: StateFlow<List<PdfDocument>> = combine(all, query) { list, q ->
        val t = q.trim()
        if (t.isEmpty()) list else list.filter { it.title.contains(t, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch { repo.sweepOrphanFiles() }
    }

    fun file(rel: String): File = repo.files.file(rel)

    fun importPdfs(uris: List<Uri>, openFirst: ((Long) -> Unit)? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            importing.value = true
            error.value = null
            var firstId: Long? = null
            try {
                for (uri in uris) {
                    val doc = importer.import(uri)
                    if (firstId == null) firstId = doc.id
                }
                if (uris.size == 1 && firstId != null) openFirst?.invoke(firstId)
            } catch (e: PdfImportError) {
                error.value = e
            } catch (_: Throwable) {
                error.value = PdfImportError.Invalid
            } finally {
                importing.value = false
            }
        }
    }

    fun openUrlDialog() {
        urlImport.update {
            if (it.downloading) it.copy(open = true)
            else UrlImportState(open = true)
        }
    }

    fun dismissUrlDialog() {
        if (urlImport.value.downloading) return
        urlImport.value = UrlImportState()
    }

    fun updateUrlInput(value: String) {
        urlImport.update {
            if (it.downloading) it
            else it.copy(
                url = value,
                detectedSource = if (value.isBlank()) null else PdfUrlResolver.detectSource(value),
                error = null,
            )
        }
    }

    fun updateUrlTitle(value: String) {
        urlImport.update {
            if (it.downloading) it else it.copy(title = value)
        }
    }

    fun submitUrlDownload(openDocument: (Long) -> Unit) {
        val snapshot = urlImport.value
        if (snapshot.downloading) return
        val rawUrl = snapshot.url.trim()
        val folderRef = PdfUrlResolver.parseGoogleDriveFolder(rawUrl)
        if (folderRef != null) {
            urlImport.value = UrlImportState()
            openDriveFolder(folderRef)
            return
        }
        val resolved = PdfUrlResolver.resolve(rawUrl)
        val err = resolved.exceptionOrNull()
        if (err != null) {
            urlImport.update { it.copy(error = err as? Exception ?: PdfDownloadError.InvalidUrl) }
            return
        }
        val source = resolved.getOrThrow().source
        val customTitle = snapshot.title.trim().ifEmpty { null }
        error.value = null
        urlImport.update {
            it.copy(
                url = rawUrl,
                detectedSource = source,
                downloading = true,
                progress = PdfDownloadProgress(0L, -1L, PdfDownloadProgress.Phase.CONNECTING),
                error = null,
            )
        }
        urlJob = viewModelScope.launch {
            try {
                val doc = importer.importFromUrl(rawUrl, customTitle) { progress ->
                    urlImport.update { s -> if (s.downloading) s.copy(progress = progress) else s }
                }
                urlImport.value = UrlImportState()
                openDocument(doc.id)
            } catch (e: CancellationException) {
                urlImport.update { it.copy(downloading = false, progress = null) }
                throw e
            } catch (e: PdfDownloadError) {
                urlImport.update { it.copy(downloading = false, progress = null, error = e) }
            } catch (e: PdfImportError) {
                urlImport.update { it.copy(downloading = false, progress = null, error = e) }
            } catch (_: Throwable) {
                urlImport.update { it.copy(downloading = false, progress = null, error = PdfDownloadError.Network) }
            } finally {
                urlJob = null
            }
        }
    }

    fun cancelUrlDownload() {
        urlJob?.cancel()
        urlJob = null
        urlImport.update { it.copy(downloading = false, progress = null, error = null) }
    }

    fun openDriveFolder(ref: DriveFolderRef) {
        folderJob?.cancel()
        folderState.value = DriveFolderUiState(open = true, stack = listOf(ref), loading = true)
        loadDriveFolder(ref)
    }

    fun openSubfolder(entry: DriveFolderEntry) {
        if (entry.kind != DriveEntryKind.FOLDER || folderState.value.batchRunning) return
        val ref = DriveFolderRef(entry.id, entry.resourceKey)
        val nextStack = folderState.value.stack + ref
        folderJob?.cancel()
        folderState.value = DriveFolderUiState(open = true, stack = nextStack, loading = true)
        loadDriveFolder(ref)
    }

    fun navigateFolderUp() {
        val cur = folderState.value
        if (cur.batchRunning || cur.stack.size <= 1) return
        val prevStack = cur.stack.dropLast(1)
        val target = prevStack.last()
        folderJob?.cancel()
        folderState.value = DriveFolderUiState(open = true, stack = prevStack, loading = true)
        loadDriveFolder(target)
    }

    fun retryLoadFolder() {
        val target = folderState.value.stack.lastOrNull() ?: return
        if (folderState.value.batchRunning) return
        folderJob?.cancel()
        folderState.update { it.copy(loading = true, loadError = null) }
        loadDriveFolder(target)
    }

    private fun loadDriveFolder(ref: DriveFolderRef) {
        folderJob = viewModelScope.launch {
            try {
                val listing = importer.listGoogleDriveFolder(ref)
                folderState.update { it.copy(listing = listing, loading = false, loadError = null, selectedIds = emptySet(), itemStates = emptyMap(), batchTotal = 0) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PdfDownloadError) {
                folderState.update { it.copy(loading = false, loadError = e) }
            } catch (_: Throwable) {
                folderState.update { it.copy(loading = false, loadError = PdfDownloadError.Network) }
            } finally {
                folderJob = null
            }
        }
    }

    fun toggleFolderItem(id: String) {
        folderState.update { cur ->
            if (cur.batchRunning) cur
            else {
                val next = cur.selectedIds.toMutableSet()
                if (!next.add(id)) next.remove(id)
                cur.copy(selectedIds = next)
            }
        }
    }

    fun toggleSelectAllFolderPdfs() {
        folderState.update { cur ->
            if (cur.batchRunning) return@update cur
            val pdfIds = cur.listing?.entries?.filter { it.kind == DriveEntryKind.PDF }?.map { it.id }?.toSet().orEmpty()
            val next = if (pdfIds.isNotEmpty() && cur.selectedIds.containsAll(pdfIds)) emptySet() else pdfIds
            cur.copy(selectedIds = next)
        }
    }

    fun downloadSelectedFolderPdfs(openDocument: (Long) -> Unit) {
        val cur = folderState.value
        if (cur.batchRunning) return
        val targets = cur.listing?.entries
            ?.filter { it.kind == DriveEntryKind.PDF && it.id in cur.selectedIds }
            .orEmpty()
        if (targets.isEmpty()) return
        runFolderBatch(targets, openIfSingle = cur.itemStates.isEmpty(), openDocument = openDocument)
    }

    fun retryFailedFolderPdfs(openDocument: (Long) -> Unit) {
        val cur = folderState.value
        if (cur.batchRunning) return
        val failedIds = cur.itemStates.filterValues { it is DriveItemDownloadState.Failed }.keys
        val targets = cur.listing?.entries
            ?.filter { it.kind == DriveEntryKind.PDF && it.id in failedIds }
            .orEmpty()
        if (targets.isEmpty()) return
        runFolderBatch(targets, openIfSingle = false, openDocument = openDocument)
    }

    private fun runFolderBatch(
        targets: List<DriveFolderEntry>,
        openIfSingle: Boolean,
        openDocument: (Long) -> Unit,
    ) {
        val queuedStates = folderState.value.itemStates.toMutableMap()
        targets.forEach { queuedStates[it.id] = DriveItemDownloadState.Queued }
        folderState.update {
            it.copy(
                batchRunning = true,
                batchTotal = targets.size,
                itemStates = queuedStates,
            )
        }
        folderJob = viewModelScope.launch {
            var lastSavedId: Long? = null
            var savedCount = 0
            try {
                for (entry in targets) {
                    val customTitle = PdfUrlResolver.sanitizeTitle(entry.name)
                    folderState.update { cur ->
                        cur.copy(itemStates = cur.itemStates + (entry.id to DriveItemDownloadState.Downloading(null)))
                    }
                    try {
                        val doc = importer.importFromUrl(entry.url, customTitle) { progress ->
                            folderState.update { cur ->
                                if (!cur.batchRunning) cur
                                else cur.copy(
                                    itemStates = cur.itemStates + (entry.id to DriveItemDownloadState.Downloading(progress)),
                                )
                            }
                        }
                        savedCount++
                        lastSavedId = doc.id
                        folderState.update { cur ->
                            cur.copy(
                                selectedIds = cur.selectedIds - entry.id,
                                itemStates = cur.itemStates + (entry.id to DriveItemDownloadState.Saved(doc.id)),
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: PdfDownloadError) {
                        folderState.update { cur ->
                            cur.copy(itemStates = cur.itemStates + (entry.id to DriveItemDownloadState.Failed(e)))
                        }
                    } catch (e: PdfImportError) {
                        folderState.update { cur ->
                            cur.copy(itemStates = cur.itemStates + (entry.id to DriveItemDownloadState.Failed(e)))
                        }
                    } catch (_: Throwable) {
                        folderState.update { cur ->
                            cur.copy(itemStates = cur.itemStates + (entry.id to DriveItemDownloadState.Failed(PdfDownloadError.Network)))
                        }
                    }
                }
                if (openIfSingle && targets.size == 1 && savedCount == 1 && lastSavedId != null) {
                    folderState.value = DriveFolderUiState()
                    openDocument(lastSavedId)
                }
            } catch (e: CancellationException) {
                folderState.update { cur ->
                    val cleaned = cur.itemStates.filterValues {
                        it !is DriveItemDownloadState.Queued && it !is DriveItemDownloadState.Downloading
                    }
                    cur.copy(batchRunning = false, itemStates = cleaned)
                }
                throw e
            } finally {
                folderState.update { it.copy(batchRunning = false) }
                folderJob = null
            }
        }
    }

    fun cancelFolderBatch() {
        folderJob?.cancel()
        folderJob = null
        folderState.update { cur ->
            val cleaned = cur.itemStates.filterValues {
                it !is DriveItemDownloadState.Queued && it !is DriveItemDownloadState.Downloading
            }
            cur.copy(batchRunning = false, itemStates = cleaned)
        }
    }

    fun closeFolderDialog() {
        if (folderState.value.batchRunning) return
        folderJob?.cancel()
        folderJob = null
        folderState.value = DriveFolderUiState()
    }

    fun delete(doc: PdfDocument) = viewModelScope.launch { repo.delete(doc) }
    fun clearError() { error.value = null }
}

@Composable
fun ReadLibraryScreen(
    onOpenDocument: (Long) -> Unit,
    vm: ReadLibraryViewModel = hiltViewModel(),
) {
    val docs by vm.documents.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val urlState by vm.urlImport.collectAsStateWithLifecycle()
    val folderState by vm.folderState.collectAsStateWithLifecycle()
    val wide = widthClass().wide
    var addMenuOpen by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importPdfs(uris, openFirst = onOpenDocument)
    }

    val busy = importing || urlState.downloading || folderState.batchRunning

    Column(Modifier.fillMaxSize().themeBackground(LocalAppTheme.current)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(UiR.string.nav_read), fontFamily = Jakarta, fontWeight = FontWeight.W800, fontSize = 22.sp, color = Tokens.Ink)
                Text(stringResource(UiR.string.read_subtitle), fontFamily = Jakarta, fontSize = 13.sp, color = Tokens.InkFaint)
            }
            if (busy) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Tokens.Ink, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
            }
            Box {
                PrimaryPill(
                    text = "+ " + stringResource(UiR.string.read_add_pdf).uppercase(),
                    enabled = !busy,
                    letterSpaced = true,
                    onClick = { addMenuOpen = true },
                )
                DropdownMenu(expanded = addMenuOpen, onDismissRequest = { addMenuOpen = false }) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Outlined.FolderOpen, contentDescription = null) },
                        text = { Text(stringResource(UiR.string.read_add_from_device), fontFamily = Jakarta, fontWeight = FontWeight.W600) },
                        onClick = {
                            addMenuOpen = false
                            picker.launch(arrayOf("application/pdf"))
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Outlined.CloudDownload, contentDescription = null) },
                        text = {
                            Column {
                                Text(stringResource(UiR.string.read_add_from_url), fontFamily = Jakarta, fontWeight = FontWeight.W600)
                                Text(
                                    stringResource(UiR.string.read_add_from_url_note),
                                    fontFamily = Jakarta,
                                    fontSize = 11.sp,
                                    color = Tokens.InkSoft,
                                )
                            }
                        },
                        onClick = {
                            addMenuOpen = false
                            vm.openUrlDialog()
                        },
                    )
                }
            }
        }

        if (docs.isNotEmpty() || query.isNotBlank()) {
            SearchField(
                value = query,
                onValueChange = { vm.query.value = it },
                placeholder = stringResource(UiR.string.read_search_hint),
                onGo = {},
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        error?.let { err ->
            val msg = when (err) {
                PdfImportError.Encrypted -> stringResource(UiR.string.read_error_encrypted_pdf)
                PdfImportError.Empty -> stringResource(UiR.string.studio_error_no_pages)
                else -> stringResource(UiR.string.read_error_invalid_pdf)
            }
            Text(
                msg,
                style = MaterialTheme.typography.bodySmall,
                color = Tokens.Error,
                modifier = Modifier.fillMaxWidth().clickable { vm.clearError() }.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (wide) 150.dp else 112.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (docs.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, tint = Tokens.InkFaint, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(UiR.string.read_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Tokens.InkSoft,
                        )
                        Spacer(Modifier.height(16.dp))
                        PrimaryPill(
                            text = stringResource(UiR.string.read_add_from_device).uppercase(),
                            enabled = !busy,
                            onClick = { picker.launch(arrayOf("application/pdf")) },
                            letterSpaced = true,
                        )
                        Spacer(Modifier.height(8.dp))
                        TextAction(
                            text = stringResource(UiR.string.read_add_from_url),
                            color = Tokens.SkyDeep,
                            onClick = { if (!busy) vm.openUrlDialog() },
                        )
                    }
                }
            } else {
                items(docs, key = { it.id }) { doc ->
                    PdfCard(
                        doc = doc,
                        cover = doc.coverRelPath?.let(vm::file),
                        onOpen = { onOpenDocument(doc.id) },
                        onDelete = { vm.delete(doc) },
                    )
                }
            }
        }
    }

    if (urlState.open) {
        AddPdfFromUrlDialog(
            state = urlState,
            onUrlChange = vm::updateUrlInput,
            onTitleChange = vm::updateUrlTitle,
            onSubmit = { vm.submitUrlDownload(onOpenDocument) },
            onCancelDownload = vm::cancelUrlDownload,
            onDismiss = vm::dismissUrlDialog,
        )
    }

    if (folderState.open) {
        DriveFolderDialog(
            state = folderState,
            onBack = vm::navigateFolderUp,
            onOpenSubfolder = vm::openSubfolder,
            onToggleSelect = vm::toggleFolderItem,
            onToggleSelectAll = vm::toggleSelectAllFolderPdfs,
            onDownloadSelected = { vm.downloadSelectedFolderPdfs(onOpenDocument) },
            onRetryFailed = { vm.retryFailedFolderPdfs(onOpenDocument) },
            onCancelBatch = vm::cancelFolderBatch,
            onRetryLoad = vm::retryLoadFolder,
            onOpenSaved = { docId ->
                vm.closeFolderDialog()
                onOpenDocument(docId)
            },
            onDismiss = vm::closeFolderDialog,
        )
    }
}

@Composable
private fun PdfCard(
    doc: PdfDocument,
    cover: File?,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val thumb by produceState<ImageBitmap?>(null, cover) {
        value = if (cover != null && cover.isFile) {
            withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(cover.path)?.asImageBitmap() }.getOrNull() }
        } else null
    }
    Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))
                .background(Tokens.Card).border(1.dp, Tokens.Border, RoundedCornerShape(10.dp)),
        ) {
            if (thumb != null) {
                Image(thumb!!, contentDescription = doc.title, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            } else {
                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, tint = Tokens.InkFaint, modifier = Modifier.size(36.dp).align(Alignment.Center))
            }
            Box(Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(UiR.string.cd_more), tint = Tokens.Ink)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(UiR.string.action_delete)) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            doc.title,
            fontFamily = Jakarta,
            fontWeight = FontWeight.W700,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            color = Tokens.Ink,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(UiR.string.studio_page_of, doc.lastPage + 1, doc.pageCount.coerceAtLeast(1)),
            fontFamily = Jakarta,
            fontSize = 11.sp,
            color = Tokens.InkSoft,
            maxLines = 1,
        )
    }
}
