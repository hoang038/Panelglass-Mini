package com.smnexstudio.panelglass.core.data.repo

import com.smnexstudio.panelglass.core.model.SfxCacheEntry
import javax.inject.Inject
import javax.inject.Singleton

/** In-memory SFX cache (Mini: no persistent SFX cache). */
@Singleton
class SfxCacheRepository @Inject constructor() {
    private val cache = mutableMapOf<String, String>()

    fun lookup(keys: Collection<String>): Map<String, String> =
        if (keys.isEmpty()) emptyMap() else keys.associateWith { cache[it] }.filterValues { it != null }.mapValues { it.value!! }

    fun store(entries: Map<String, String>) {
        cache.putAll(entries)
    }

    fun clear() {
        cache.clear()
    }
}
