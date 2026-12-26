package com.smnexstudio.panelglass.core.model

import com.smnexstudio.panelglass.core.model.Lang

/** A cached SFX (sound effect) translation, keyed by normalized text + language pair. */
data class SfxCacheEntry(
    val key: String,
    val translated: String,
) {
    companion object {
        fun keyOf(norm: String, src: Lang, tgt: Lang): String = "$norm|${src.code}|${tgt.code}"
    }
}
