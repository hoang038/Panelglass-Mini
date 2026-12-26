package com.smnexstudio.panelglass.core.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smnexstudio.panelglass.core.model.TranslationCache
import kotlinx.coroutines.flow.Flow

@Dao
interface TranslationCacheDao {
    @Query("SELECT * FROM translation_cache WHERE cacheKey = :cacheKey")
    fun observe(cacheKey: String): Flow<TranslationCache?>

    @Query("SELECT * FROM translation_cache WHERE cacheKey = :cacheKey")
    suspend fun get(cacheKey: String): TranslationCache?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: TranslationCache)

    @Delete
    suspend fun delete(entry: TranslationCache)

    @Query("DELETE FROM translation_cache")
    suspend fun clear()
}
