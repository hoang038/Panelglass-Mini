package com.smnexstudio.panelglass.feature.read

import android.graphics.Bitmap
import com.smnexstudio.panelglass.core.data.prefs.SettingsRepository
import com.smnexstudio.panelglass.core.model.EngineFailure
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.ImageSource
import com.smnexstudio.panelglass.core.model.Lang
import com.smnexstudio.panelglass.core.model.Patch
import com.smnexstudio.panelglass.core.model.ReadEraseMode
import com.smnexstudio.panelglass.core.model.Settings
import com.smnexstudio.panelglass.core.model.TranslateConfig
import com.smnexstudio.panelglass.core.pipeline.Stage
import com.smnexstudio.panelglass.core.pipeline.TranslationPipeline
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of translating one rendered PDF page offline. */
data class OfflinePageTranslation(
    val engineId: EngineId,
    val patches: List<Patch>,
    val failure: EngineFailure? = null,
    val regionCount: Int = 0,
)

/**
 * Translates a single PDF page strictly offline using [TranslationPipeline].
 * Mini only offers Google Translate (ML Kit), so no local model is involved.
 */
@Singleton
class OfflinePageTranslator @Inject constructor(
    private val pipeline: TranslationPipeline,
    private val settingsRepo: SettingsRepository,
) {
    fun resolveOfflineEngine(settings: Settings): EngineId = when {
        !settings.engineId.needsKey && settings.engineId.offered -> settings.engineId
        !settings.readOfflineEngineId.needsKey && settings.readOfflineEngineId.offered -> settings.readOfflineEngineId
        else -> EngineId.GOOGLE
    }

    suspend fun translatePage(
        bitmap: Bitmap,
        docId: Long,
        pageIndex: Int,
        srcLang: Lang?,
        tgtLang: Lang?,
        eraseMode: ReadEraseMode?,
        bypassCache: Boolean = false,
        onStage: (Stage) -> Unit = {},
    ): OfflinePageTranslation {
        val settings = settingsRepo.current()
        val engineId = resolveOfflineEngine(settings)
        val cfg = TranslateConfig(
            src = srcLang ?: settings.defaultSourceLang,
            tgt = tgtLang ?: settings.defaultTargetLang,
            engineId = engineId,
            sfxMode = settings.sfxMode,
            freeTextMode = settings.freeTextMode,
            fontId = settings.readerFontId,
            fontBold = settings.readerFontBold,
            fontItalic = settings.readerFontItalic,
            patchQuality = settings.patchQuality,
            seriesKey = "read:$docId",
            notes = settings.translationNotes,
            eraseMode = eraseMode ?: settings.readEraseMode,
        )
        val patches = ArrayList<Patch>()
        return try {
            val result = pipeline.translate(
                source = ImageSource.Native(bitmap),
                cfg = cfg,
                imageId = "read_${docId}_p$pageIndex",
                bypassCache = bypassCache,
                dropEdgeCut = false,
                onStage = onStage,
                onPatch = { patches += it },
            )
            result.fold(
                onSuccess = { page ->
                    OfflinePageTranslation(engineId = engineId, patches = patches, regionCount = page.regionCount)
                },
                onFailure = { err ->
                    val failure = (err as? com.smnexstudio.panelglass.core.model.EngineException)?.failure
                        ?: EngineFailure.Unavailable(engineId, err.message.orEmpty())
                    OfflinePageTranslation(engineId = engineId, patches = emptyList(), failure = failure)
                },
            )
        } finally {
        }
    }
}
