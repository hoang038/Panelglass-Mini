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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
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
import com.smnexstudio.panelglass.core.data.repo.ReadRepository
import com.smnexstudio.panelglass.core.model.PdfDocument
import com.smnexstudio.panelglass.core.ui.Jakarta
import com.smnexstudio.panelglass.core.ui.LocalAppTheme
import com.smnexstudio.panelglass.core.ui.PrimaryPill
import com.smnexstudio.panelglass.core.ui.SearchField
import com.smnexstudio.panelglass.core.ui.Tokens
import com.smnexstudio.panelglass.core.ui.themeBackground
import com.smnexstudio.panelglass.core.ui.widthClass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import com.smnexstudio.panelglass.core.ui.R as UiR

@HiltViewModel
class ReadLibraryViewModel @Inject constructor(
    private val repo: ReadRepository,
    private val store: PdfDocumentStore,
) : ViewModel() {
    val query = MutableStateFlow("")
    val importing = MutableStateFlow(false)
    val error = MutableStateFlow<PdfImportError?>(null)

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
                    val doc = store.import(uri)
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
    val wide = widthClass().wide

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importPdfs(uris, openFirst = onOpenDocument)
    }

    Column(Modifier.fillMaxSize().themeBackground(LocalAppTheme.current)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(UiR.string.nav_read), fontFamily = Jakarta, fontWeight = FontWeight.W800, fontSize = 22.sp, color = Tokens.Ink)
                Text(stringResource(UiR.string.read_subtitle), fontFamily = Jakarta, fontSize = 13.sp, color = Tokens.InkFaint)
            }
            if (importing) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Tokens.Ink, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
            }
            PrimaryPill(
                text = "+ " + stringResource(UiR.string.read_add_pdf).uppercase(),
                enabled = !importing,
                letterSpaced = true,
                onClick = { picker.launch(arrayOf("application/pdf")) },
            )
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
                            text = stringResource(UiR.string.read_add_pdf).uppercase(),
                            onClick = { picker.launch(arrayOf("application/pdf")) },
                            letterSpaced = true,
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
