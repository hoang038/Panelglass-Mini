package com.smnexstudio.panelglass.feature.read

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smnexstudio.panelglass.core.data.prefs.SettingsRepository
import com.smnexstudio.panelglass.core.data.repo.ReadRepository
import com.smnexstudio.panelglass.core.engine.mt.LanguagePackStore
import com.smnexstudio.panelglass.core.model.EngineFailure
import com.smnexstudio.panelglass.core.model.Lang
import com.smnexstudio.panelglass.core.model.Patch
import com.smnexstudio.panelglass.core.model.PdfDocument
import com.smnexstudio.panelglass.core.model.ReadEraseMode
import com.smnexstudio.panelglass.core.model.ReadScrollMode
import com.smnexstudio.panelglass.core.model.Settings
import com.smnexstudio.panelglass.core.pipeline.Stage
import com.smnexstudio.panelglass.core.ui.ChoiceSheet
import com.smnexstudio.panelglass.core.ui.Jakarta
import com.smnexstudio.panelglass.core.ui.PrimaryPill
import com.smnexstudio.panelglass.core.ui.TextAction
import com.smnexstudio.panelglass.core.ui.Tokens
import com.smnexstudio.panelglass.core.ui.message
import com.smnexstudio.panelglass.core.ui.uiName
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.roundToInt
import com.smnexstudio.panelglass.core.ui.R as UiR

data class PageOverlayState(
    val patches: List<Patch> = emptyList(),
    val visible: Boolean = true,
    val busy: Boolean = false,
    val stage: Stage? = null,
    val failure: EngineFailure? = null,
)

@HiltViewModel
class ReadViewerViewModel @Inject constructor(
    private val repo: ReadRepository,
    private val settingsRepo: SettingsRepository,
    private val translator: OfflinePageTranslator,
    private val packs: LanguagePackStore,
    handle: SavedStateHandle,
) : ViewModel() {
    val docId: Long = handle.get<String>("docId")?.toLongOrNull() ?: 0L

    val document: StateFlow<PdfDocument?> = repo.document(docId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val settings: StateFlow<Settings> = settingsRepo.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    val currentPage = MutableStateFlow(0)
    val eraseModeOverride = MutableStateFlow<ReadEraseMode?>(null)
    val overlays = MutableStateFlow<Map<Int, PageOverlayState>>(emptyMap())

    private var renderer: PdfPageRenderer? = null
    private var rendererFor: String? = null

    init {
        viewModelScope.launch {
            val doc = repo.getDocument(docId) ?: return@launch
            currentPage.value = doc.lastPage.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
            repo.update(doc.copy(lastOpenedAt = System.currentTimeMillis()))
        }
    }

    private fun rendererForDoc(doc: PdfDocument): PdfPageRenderer {
        renderer?.takeIf { rendererFor == doc.fileRelPath }?.let { return it }
        renderer?.close()
        val r = PdfPageRenderer(repo.files.file(doc.fileRelPath))
        renderer = r
        rendererFor = doc.fileRelPath
        return r
    }

    suspend fun renderPage(doc: PdfDocument, index: Int): Bitmap? = rendererForDoc(doc).render(index)

    fun onPageChanged(index: Int) {
        currentPage.value = index
        val doc = document.value ?: return
        if (doc.lastPage == index) return
        viewModelScope.launch {
            repo.update(doc.copy(lastPage = index.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))))
        }
    }

    fun setScrollMode(mode: ReadScrollMode?) = viewModelScope.launch {
        val doc = document.value ?: return@launch
        repo.update(doc.copy(scrollMode = mode))
    }

    fun setLanguages(src: Lang?, tgt: Lang?) = viewModelScope.launch {
        val doc = document.value ?: return@launch
        repo.update(doc.copy(srcLang = src, tgtLang = tgt))
        overlays.value = emptyMap()
    }

    fun setEraseMode(mode: ReadEraseMode) {
        eraseModeOverride.value = mode
    }

    fun toggleOverlay(index: Int) {
        overlays.update { map ->
            val cur = map[index] ?: return@update map
            map + (index to cur.copy(visible = !cur.visible))
        }
    }

    fun translateCurrentPage(bypassCache: Boolean = false) {
        val doc = document.value ?: return
        val index = currentPage.value
        if (overlays.value[index]?.busy == true) return
        viewModelScope.launch {
            overlays.update { it + (index to PageOverlayState(busy = true, stage = Stage.CACHE)) }
            val bmp = renderPage(doc, index)
            if (bmp == null) {
                overlays.update {
                    it + (index to PageOverlayState(failure = EngineFailure.Unavailable(translator.resolveOfflineEngine(settings.value), "Unreadable page")))
                }
                return@launch
            }
            val result = translator.translatePage(
                bitmap = bmp,
                docId = doc.id,
                pageIndex = index,
                srcLang = doc.srcLang,
                tgtLang = doc.tgtLang,
                eraseMode = eraseModeOverride.value,
                bypassCache = bypassCache,
                onStage = { st ->
                    overlays.update { map ->
                        val cur = map[index] ?: PageOverlayState(busy = true)
                        map + (index to cur.copy(busy = true, stage = st))
                    }
                },
            )
            overlays.update {
                it + (
                    index to PageOverlayState(
                        patches = result.patches,
                        visible = true,
                        busy = false,
                        failure = result.failure,
                    )
                )
            }
        }
    }

    fun downloadPacksAndRetry(tags: List<String>) = viewModelScope.launch {
        val index = currentPage.value
        overlays.update { it + (index to PageOverlayState(busy = true, stage = Stage.CACHE)) }
        if (packs.downloadNow(tags)) {
            overlays.update { it - index }
            translateCurrentPage(bypassCache = true)
        } else {
            overlays.update {
                it + (index to PageOverlayState(failure = EngineFailure.PackMissing(translator.resolveOfflineEngine(settings.value), tags)))
            }
        }
    }

    fun clearFailure(index: Int) {
        overlays.update { map ->
            val cur = map[index] ?: return@update map
            map + (index to cur.copy(failure = null))
        }
    }

    override fun onCleared() {
        renderer?.close()
        renderer = null
        rendererFor = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadViewerScreen(
    onBack: () -> Unit,
    vm: ReadViewerViewModel = hiltViewModel(),
) {
    val doc by vm.document.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val pageIndex by vm.currentPage.collectAsStateWithLifecycle()
    val overlays by vm.overlays.collectAsStateWithLifecycle()
    val eraseOverride by vm.eraseModeOverride.collectAsStateWithLifecycle()
    var hudVisible by remember { mutableStateOf(true) }
    var showLangSheet by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var pickSrc by remember { mutableStateOf(false) }
    var pickTgt by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val d = doc ?: return
    val total = d.pageCount.coerceAtLeast(1)
    val scrollMode = d.scrollMode ?: settings.readScrollMode
    val effSrc = d.srcLang ?: settings.defaultSourceLang
    val effTgt = d.tgtLang ?: settings.defaultTargetLang
    val effErase = eraseOverride ?: settings.readEraseMode
    val curOverlay = overlays[pageIndex]

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = pageIndex.coerceIn(0, total - 1))
    val pagerState = rememberPagerState(initialPage = pageIndex.coerceIn(0, total - 1)) { total }
    var sliderDragPage by remember { mutableStateOf<Float?>(null) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampPan(offset: Offset, scale: Float, size: IntSize): Offset {
        if (scale <= 1f || size.width == 0 || size.height == 0) return Offset.Zero
        val maxX = (size.width * (scale - 1f)) / 2f
        val maxY = (size.height * (scale - 1f)) / 2f
        return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
    }

    fun resetZoom() {
        zoomScale = 1f
        panOffset = Offset.Zero
    }

    LaunchedEffect(pageIndex, scrollMode) {
        if (scrollMode != ReadScrollMode.VERTICAL_CONTINUOUS) {
            resetZoom()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it },
    ) {
        val viewerModifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { hudVisible = !hudVisible },
                    onDoubleTap = {
                        if (zoomScale > 1.05f) {
                            resetZoom()
                        } else {
                            zoomScale = 2f
                            panOffset = Offset.Zero
                        }
                    },
                )
            }
            .pointerInput(containerSize) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextScale = (zoomScale * zoomChange).coerceIn(1f, 2f)
                            zoomScale = nextScale
                            panOffset = clampPan(panOffset + panChange, nextScale, containerSize)
                            event.changes.forEach { it.consume() }
                        } else if (zoomScale > 1.01f && pressedCount == 1) {
                            val panChange = event.calculatePan()
                            if (panChange != Offset.Zero) {
                                panOffset = clampPan(panOffset + panChange, zoomScale, containerSize)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = zoomScale
                scaleY = zoomScale
                translationX = panOffset.x
                translationY = panOffset.y
            }

        when (scrollMode) {
            ReadScrollMode.VERTICAL_CONTINUOUS -> {
                LaunchedEffect(listState, scrollMode) {
                    snapshotFlow { listState.firstVisibleItemIndex }.distinctUntilChanged().collect { vm.onPageChanged(it) }
                }
                LazyColumn(
                    state = listState,
                    userScrollEnabled = zoomScale <= 1.01f,
                    modifier = viewerModifier,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(total, key = { it }) { idx ->
                        PdfPageWithOverlay(
                            doc = d,
                            pageIndex = idx,
                            vm = vm,
                            overlay = overlays[idx],
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            ReadScrollMode.HORIZONTAL_LTR, ReadScrollMode.HORIZONTAL_RTL -> {
                LaunchedEffect(pagerState, scrollMode) {
                    snapshotFlow { pagerState.currentPage }.distinctUntilChanged().collect { vm.onPageChanged(it) }
                }
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = zoomScale <= 1.01f,
                    reverseLayout = scrollMode == ReadScrollMode.HORIZONTAL_RTL,
                    modifier = viewerModifier,
                ) { idx ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        PdfPageWithOverlay(
                            doc = d,
                            pageIndex = idx,
                            vm = vm,
                            overlay = overlays[idx],
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // Top HUD (ẩn khi mở option)
        if (hudVisible && !showOptions) {
            Row(
                Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Color(0xD910141C)).statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(UiR.string.cd_back), tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(d.title, color = Color.White, fontFamily = Jakarta, fontWeight = FontWeight.W700, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val shownPage = (sliderDragPage?.roundToInt() ?: pageIndex).coerceIn(0, total - 1)
                    Text(stringResource(UiR.string.studio_page_of, shownPage + 1, total), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
                }
                if (zoomScale > 1.01f) {
                    Text(
                        String.format(java.util.Locale.US, "%.1fx", zoomScale),
                        color = Color.White,
                        fontFamily = Jakarta,
                        fontWeight = FontWeight.W700,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .clickable { resetZoom() }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    "${effSrc.code.uppercase()} → ${effTgt.code.uppercase()}",
                    color = Tokens.Yellow,
                    fontFamily = Jakarta,
                    fontWeight = FontWeight.W800,
                    fontSize = 12.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { showLangSheet = true }.padding(horizontal = 10.dp, vertical = 8.dp),
                )
                IconButton(onClick = { showOptions = true }) {
                    Icon(Icons.Outlined.Tune, contentDescription = stringResource(UiR.string.read_options), tint = Color.White)
                }
            }
        }

        // Nút Translate luôn hiển thị (không bị ẩn khi mở option)
        Box(
            Modifier.fillMaxSize().align(Alignment.BottomEnd).padding(bottom = 70.dp, end = 16.dp),
            contentAlignment = Alignment.BottomEnd,
        ) {
            IconButton(
                onClick = { vm.translateCurrentPage() },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Translate,
                    contentDescription = stringResource(UiR.string.read_translate_offline),
                    tint = Color.White,
                )
            }
        }

        // Failure banner (e.g. missing ML Kit language pack)
        curOverlay?.failure?.let { f ->
            val context = androidx.compose.ui.platform.LocalContext.current
            Row(
                Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = if (hudVisible && !showOptions) 132.dp else 24.dp)
                    .fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xEE1F1F24)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    f.message(context, { tags -> tags.joinToString(", ") }),
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                if (f is EngineFailure.PackMissing) {
                    TextAction(stringResource(UiR.string.action_download), Tokens.Yellow) { vm.downloadPacksAndRetry(f.tags) }
                } else {
                    TextAction(stringResource(UiR.string.cd_dismiss), Color.White) { vm.clearFailure(pageIndex) }
                }
            }
        }

        // Bottom HUD: page slider (ẩn khi mở option)
        if (hudVisible && !showOptions) {
            Column(
                Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(Color(0xD910141C)).navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                if (total > 1) {
                    Slider(
                        value = (sliderDragPage ?: pageIndex.toFloat()).coerceIn(0f, (total - 1).toFloat()),
                        onValueChange = { value ->
                            sliderDragPage = value
                            val target = value.roundToInt().coerceIn(0, total - 1)
                            scope.launch {
                                when (scrollMode) {
                                    ReadScrollMode.VERTICAL_CONTINUOUS -> listState.scrollToItem(target)
                                    ReadScrollMode.HORIZONTAL_LTR, ReadScrollMode.HORIZONTAL_RTL -> pagerState.scrollToPage(target)
                                }
                            }
                        },
                        onValueChangeFinished = {
                            val target = (sliderDragPage ?: pageIndex.toFloat()).roundToInt().coerceIn(0, total - 1)
                            sliderDragPage = null
                            vm.onPageChanged(target)
                            scope.launch {
                                when (scrollMode) {
                                    ReadScrollMode.VERTICAL_CONTINUOUS -> listState.scrollToItem(target)
                                    ReadScrollMode.HORIZONTAL_LTR, ReadScrollMode.HORIZONTAL_RTL -> pagerState.scrollToPage(target)
                                }
                            }
                        },
                        valueRange = 0f..(total - 1).toFloat(),
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val hasPatches = curOverlay != null && curOverlay.patches.isNotEmpty()
                    if (hasPatches) {
                        IconButton(onClick = { vm.toggleOverlay(pageIndex) }) {
                            Icon(
                                if (curOverlay.visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = stringResource(
                                    if (curOverlay.visible) UiR.string.read_show_original else UiR.string.read_show_translated,
                                ),
                                tint = Color.White,
                            )
                        }
                        TextAction(stringResource(UiR.string.read_retranslate), Color.White) {
                            vm.translateCurrentPage(bypassCache = true)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (curOverlay?.busy == true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = Tokens.Yellow, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(UiR.string.reader_translating),
                                color = Color.White,
                                fontFamily = Jakarta,
                                fontWeight = FontWeight.W600,
                                fontSize = 13.sp,
                            )
                        }
                    } else {
                        // Nút Translate đã được tách ra bên ngoài (luôn hiển thị)
                    }
                }
            }
        }
    }

    if (showLangSheet) {
        ModalBottomSheet(onDismissRequest = { showLangSheet = false }, containerColor = Tokens.Card) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(UiR.string.set_languages), style = MaterialTheme.typography.titleLarge, color = Tokens.Ink)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { showLangSheet = false; pickSrc = true }.padding(12.dp)) {
                    Text(stringResource(UiR.string.lang_source), modifier = Modifier.weight(1f), color = Tokens.Ink)
                    Text(effSrc.uiName(), color = Tokens.SkyDeep, fontWeight = FontWeight.W700)
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { showLangSheet = false; pickTgt = true }.padding(12.dp)) {
                    Text(stringResource(UiR.string.lang_target), modifier = Modifier.weight(1f), color = Tokens.Ink)
                    Text(effTgt.uiName(), color = Tokens.SkyDeep, fontWeight = FontWeight.W700)
                }
                TextAction(stringResource(UiR.string.read_use_default_langs), Tokens.InkSoft) {
                    showLangSheet = false
                    vm.setLanguages(null, null)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
    if (pickSrc) {
        ChoiceSheet(stringResource(UiR.string.lang_source), Lang.sourceChoices, effSrc, { it.uiName() }, onPick = { vm.setLanguages(it, d.tgtLang) }, onDismiss = { pickSrc = false })
    }
    if (pickTgt) {
        ChoiceSheet(stringResource(UiR.string.lang_target), Lang.targetChoices, effTgt, { it.uiName() }, onPick = { vm.setLanguages(d.srcLang, it) }, onDismiss = { pickTgt = false })
    }
    if (showOptions) {
        ModalBottomSheet(onDismissRequest = { showOptions = false }, containerColor = Tokens.Card) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(UiR.string.read_options), style = MaterialTheme.typography.titleLarge, color = Tokens.Ink)
                Text(stringResource(UiR.string.read_scroll_direction), style = MaterialTheme.typography.labelLarge, color = Tokens.InkSoft)
                ReadScrollMode.entries.forEach { m ->
                    val label = stringResource(
                        when (m) {
                            ReadScrollMode.VERTICAL_CONTINUOUS -> UiR.string.read_scroll_vertical
                            ReadScrollMode.HORIZONTAL_LTR -> UiR.string.read_scroll_horizontal_ltr
                            ReadScrollMode.HORIZONTAL_RTL -> UiR.string.read_scroll_horizontal_rtl
                        },
                    )
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(if (m == scrollMode) Tokens.YellowTint else Color.Transparent)
                            .clickable { vm.setScrollMode(m); showOptions = false }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(label, color = Tokens.Ink, fontWeight = if (m == scrollMode) FontWeight.W700 else FontWeight.W500)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(stringResource(UiR.string.read_erase_mode), style = MaterialTheme.typography.labelLarge, color = Tokens.InkSoft)
                ReadEraseMode.entries.forEach { m ->
                    val label = stringResource(
                        when (m) {
                            ReadEraseMode.ERASE -> UiR.string.read_erase_mode_erase
                            ReadEraseMode.BLUR -> UiR.string.read_erase_mode_blur
                        },
                    )
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(if (m == effErase) Tokens.YellowTint else Color.Transparent)
                            .clickable { vm.setEraseMode(m); showOptions = false }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(label, color = Tokens.Ink, fontWeight = if (m == effErase) FontWeight.W700 else FontWeight.W500)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun PdfPageWithOverlay(
    doc: PdfDocument,
    pageIndex: Int,
    vm: ReadViewerViewModel,
    overlay: PageOverlayState?,
    modifier: Modifier = Modifier,
) {
    val bmp by produceState<Bitmap?>(null, doc.id, doc.fileRelPath, pageIndex) {
        value = vm.renderPage(doc, pageIndex)
    }
    val pageBmp = bmp
    if (pageBmp == null) {
        Box(modifier.aspectRatio(0.7f).background(Color(0xFF1A1E26)), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), color = Tokens.Yellow, strokeWidth = 2.dp)
        }
        return
    }
    val img = remember(pageBmp) { pageBmp.asImageBitmap() }
    val aspect = pageBmp.width.toFloat() / pageBmp.height.coerceAtLeast(1).toFloat()
    BoxWithConstraints(modifier.aspectRatio(aspect).background(Color.White)) {
        Image(img, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        if (overlay != null && overlay.visible && overlay.patches.isNotEmpty()) {
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()
            overlay.patches.forEach { patch ->
                val pImg = remember(patch) {
                    val direct = patch.image as? Bitmap
                    if (direct != null && !direct.isRecycled) direct.asImageBitmap()
                    else BitmapFactory.decodeByteArray(patch.webp, 0, patch.webp.size)?.asImageBitmap()
                }
                if (pImg != null) {
                    val x = (patch.xPct / 100f * wPx).roundToInt()
                    val y = (patch.yPct / 100f * hPx).roundToInt()
                    val pw = (patch.wPct / 100f * wPx).roundToInt().coerceAtLeast(1)
                    val ph = (patch.hPct / 100f * hPx).roundToInt().coerceAtLeast(1)
                    Image(
                        bitmap = pImg,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .offset { IntOffset(x, y) }
                            .size(
                                width = with(androidx.compose.ui.platform.LocalDensity.current) { pw.toDp() },
                                height = with(androidx.compose.ui.platform.LocalDensity.current) { ph.toDp() },
                            ),
                    )
                }
            }
        }
    }
}
