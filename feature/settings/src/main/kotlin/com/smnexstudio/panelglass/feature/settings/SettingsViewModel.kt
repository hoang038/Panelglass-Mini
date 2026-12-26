package com.smnexstudio.panelglass.feature.settings

import androidx.lifecycle.ViewModel
import com.smnexstudio.panelglass.core.data.prefs.SettingsRepository
import com.smnexstudio.panelglass.core.data.update.AppUpdates
import com.smnexstudio.panelglass.core.engine.EngineRegistry
import com.smnexstudio.panelglass.core.engine.EngineResolution
import com.smnexstudio.panelglass.core.engine.mt.LanguagePackStore
import com.smnexstudio.panelglass.core.model.EngineException
import com.smnexstudio.panelglass.core.model.EngineFailure
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.Lang
import com.smnexstudio.panelglass.core.model.NetworkKind
import com.smnexstudio.panelglass.core.model.ReadEraseMode
import com.smnexstudio.panelglass.core.model.ReadScrollMode
import com.smnexstudio.panelglass.core.model.RegionItem
import com.smnexstudio.panelglass.core.model.RegionKind
import com.smnexstudio.panelglass.core.model.Settings
import com.smnexstudio.panelglass.core.model.TextNorm
import com.smnexstudio.panelglass.core.model.TranslateRequest
import com.smnexstudio.panelglass.core.model.TranslatedItem
import com.smnexstudio.panelglass.core.ui.R as UiR
import com.smnexstudio.panelglass.core.ui.uiName
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** "Hello, how are you?" in [this] language: the Try box's starting text for that source language. */
val Lang.trySample: String
    get() = when (this) {
        Lang.JA -> "こんにちは、お元気ですか？"
        Lang.KO -> "안녕하세요, 어떻게 지내세요?"
        Lang.ZH -> "你好，你好吗？"
        Lang.ZH_TW -> "你好，你好嗎？"
        Lang.EN -> "Hello, how are you?"
        Lang.ES -> "Hola, ¿cómo estás?"
        Lang.FR -> "Bonjour, comment allez-vous ?"
        Lang.DE -> "Hallo, wie geht es dir?"
        Lang.IT -> "Ciao, come stai?"
        Lang.PT -> "Olá, como vai você?"
        Lang.RU -> "Привет, как дела?"
        Lang.ID -> "Halo, apa kabar?"
        Lang.VI -> "Xin chào, bạn khỏe không?"
        Lang.TH -> "สวัสดี คุณสบายดีไหม"
        Lang.AR -> "مرحبًا، كيف حالك؟"
        Lang.HI -> "नमस्ते, आप कैसे हैं?"
    }

/** State of the "Try a translation" box. */
data class TryState(
    val input: String = Lang.JA.trySample,
    val running: Boolean = false,
    val output: String? = null,
    val via: String? = null,
    val failure: EngineFailure? = null,
)

/** Why a backup or a restore did not happen. */
enum class BackupFailure { WRITE, UNREADABLE, NEWER, RESTORE }

internal const val TRY_TIMEOUT_MS = 45_000L

enum class BlockListUpdate { IDLE, RUNNING, DONE, FAILED }

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val registry: EngineRegistry,
    @ApplicationContext private val context: Context,
    private val packStore: LanguagePackStore,
    private val updates: AppUpdates,
    private val patchCache: com.smnexstudio.panelglass.core.data.cache.PatchCache,
) : ViewModel() {
    val settings: StateFlow<Settings> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())
    val keys: StateFlow<Set<EngineId>> = registry.observeKeys().stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    /** Engines offered in Mini: only Google Translate (ML Kit). */
    val engines: List<EngineId> get() = EngineId.entries.filter { it.offered }
    val packState: StateFlow<com.smnexstudio.panelglass.core.engine.mt.PackState> = packStore.state

    /** The pairs set lately, newest first; Settings › Languages offers them as chips. */
    val recentPairs: StateFlow<List<Pair<Lang, Lang>>> = repo.recentPairs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The reader's "Translate page" target, an ML Kit tag. */
    val pageTarget: StateFlow<String> = repo.pageTranslateTargetFlow.stateIn(viewModelScope, SharingStarted.Eagerly, "en")
    fun setPageTarget(tag: String) = viewModelScope.launch { repo.setPageTranslateTarget(tag) }

    private val _blockListUpdate = MutableStateFlow(BlockListUpdate.IDLE)
    val blockListUpdate: StateFlow<BlockListUpdate> = _blockListUpdate

    // ---- reading -----------------------------------------------------------------------------
    fun setReadScrollMode(v: ReadScrollMode) = viewModelScope.launch { repo.setReadScrollMode(v) }
    fun setReadEraseMode(v: ReadEraseMode) = viewModelScope.launch { repo.setReadEraseMode(v) }
    fun setReadOfflineEngineId(v: EngineId) = viewModelScope.launch { repo.setReadOfflineEngineId(v) }
    fun setReaderFont(id: String?) = viewModelScope.launch { repo.setReaderFont(id) }
    fun setReaderFontBold(v: Boolean) = viewModelScope.launch { repo.setReaderFontBold(v) }
    fun setReaderFontItalic(v: Boolean) = viewModelScope.launch { repo.setReaderFontItalic(v) }
    fun updateBlockLists() { _blockListUpdate.value = BlockListUpdate.IDLE }

    // ---- languages ---------------------------------------------------------------------------
    fun setSrc(l: Lang) = viewModelScope.launch { repo.setSource(l) }
    fun setTgt(l: Lang) = viewModelScope.launch { repo.setTarget(l) }
    fun setLanguages(src: Lang, tgt: Lang) = viewModelScope.launch { repo.setLanguages(src, tgt) }

    fun canSwap(s: Settings): Boolean = s.defaultTargetLang in com.smnexstudio.panelglass.core.model.Lang.sourceChoices && s.defaultSourceLang in com.smnexstudio.panelglass.core.model.Lang.targetChoices

    fun swapLanguages() = viewModelScope.launch {
        val s = repo.current()
        if (canSwap(s)) repo.setLanguages(s.defaultTargetLang, s.defaultSourceLang)
    }

    fun resetTranslationNotes() = viewModelScope.launch { repo.setTranslationNotes(com.smnexstudio.panelglass.core.model.TranslationNotes.DEFAULT) }

    // ---- browsing ----------------------------------------------------------------------------
    fun setAdBlock(v: Boolean) = viewModelScope.launch { repo.setAdBlockDefault(v) }
    fun setDownloadWifiOnly(v: Boolean) = viewModelScope.launch { repo.setDownloadWifiOnly(v) }
    fun setSfxMode(v: com.smnexstudio.panelglass.core.model.SfxMode) = viewModelScope.launch { repo.setSfxMode(v) }

    // ---- translation -------------------------------------------------------------------------
    private val _tryState = MutableStateFlow(TryState())
    val tryState: StateFlow<TryState> = _tryState

    private var tryJob: Job? = null

    fun setTryInput(s: String) = _tryState.update { it.copy(input = s) }

    fun cancelTry() {
        tryJob?.cancel(); tryJob = null
        _tryState.update { it.copy(running = false) }
    }

    fun tryTranslate() {
        val text = _tryState.value.input.trim()
        if (text.isEmpty()) return
        tryJob?.cancel()
        tryJob = viewModelScope.launch {
            _tryState.update { it.copy(running = true, output = null, via = null, failure = null) }
            val s = settings.value
            val engine = when (val r = registry.resolveSelected()) {
                is EngineResolution.Failed -> { _tryState.update { it.copy(running = false, failure = r.failure) }; return@launch }
                is EngineResolution.Ready -> r.engine
            }
            val req = TranslateRequest(listOf(RegionItem(0, "try", RegionKind.ENCLOSED, text)), s.defaultSourceLang, s.defaultTargetLang)
            try {
                val out = kotlinx.coroutines.withTimeoutOrNull(TRY_TIMEOUT_MS) { registry.translate(req) }
                    ?: run {
                        _tryState.update { it.copy(running = false, failure = EngineFailure.Network(engine.id, NetworkKind.TIMEOUT)) }
                        return@launch
                    }
                val via = listOfNotNull(out.engine.uiName(context), "${out.elapsedMs} ms").joinToString(" · ")
                _tryState.update { it.copy(running = false, output = out.items.firstOrNull()?.text ?: "", via = via) }
            } catch (e: EngineException) {
                _tryState.update { it.copy(running = false, failure = e.failure) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _tryState.update { it.copy(running = false, failure = EngineFailure.Unavailable(s.engineId)) }
            }
        }
    }

    /** Download an ML Kit language pack. */
    fun downloadPack(tag: String) = packStore.download(listOf(tag))
    fun deletePack(tag: String) = packStore.delete(tag)

    /** The Try box's "Download": fetch the missing packs, then run the same text again. */
    fun downloadPacksAndTry(tags: List<String>) {
        tryJob?.cancel()
        tryJob = viewModelScope.launch {
            _tryState.update { it.copy(running = true, failure = null) }
            val ok = packStore.downloadNow(tags)
            _tryState.update { it.copy(running = false) }
            if (ok) tryTranslate()
            else _tryState.update { it.copy(failure = EngineFailure.Unavailable(EngineId.GOOGLE, context.getString(UiR.string.pack_failed))) }
        }
    }

    /** Drops every cached translated page; the reader makes them again as pages are read. */
    fun clearPageCache() = viewModelScope.launch {
        patchCache.clear()
    }

    // ---- engine ------------------------------------------------------------------------------
    fun selectEngine(id: EngineId) = viewModelScope.launch {
        repo.setEngine(id)
    }

    fun clearNeedsKey() { }

    /** The installed version. */
    val appVersion: String get() = updates.currentVersion
    fun checkForUpdates() = updates.checkNow()
    fun setAutoUpdateCheck(v: Boolean) = viewModelScope.launch { repo.setAutoUpdateCheck(v) }
}
