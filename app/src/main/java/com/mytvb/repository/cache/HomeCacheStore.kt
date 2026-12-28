package com.mytvb.repository.cache

import com.google.gson.reflect.TypeToken
import com.mytvb.model.lane.HomeLaneSection
import com.mytvb.core.common.cache.FileCacheManager

object HomeCacheStore {

    private const val SECTION_CACHE_SCHEMA_VERSION = 1

    /** 缓存距今多久（ms）；无时间戳时返回 -1，仅用于日志。 */
    fun cacheAgeMs(savedAtMs: Long): Long {
        return if (savedAtMs > 0L) System.currentTimeMillis() - savedAtMs else -1L
    }

    fun isExpired(savedAtMs: Long, maxAgeMs: Long): Boolean {
        return savedAtMs > 0L && System.currentTimeMillis() - savedAtMs > maxAgeMs
    }

    data class CachedSections(
        val items: List<HomeLaneSection>,
        val savedAtMs: Long = 0L,
        val schemaVersion: Int = 0
    )

    private data class SectionCacheEnvelope(
        val schemaVersion: Int = SECTION_CACHE_SCHEMA_VERSION,
        val savedAtMs: Long = System.currentTimeMillis(),
        val items: List<HomeLaneSection> = emptyList()
    )

    suspend fun readCachedSections(cacheKey: String): CachedSections {
        val envelopeType = object : TypeToken<SectionCacheEnvelope>() {}.type
        val envelope = FileCacheManager.getAsync<SectionCacheEnvelope>(cacheKey, envelopeType)
        if (envelope != null && envelope.schemaVersion == SECTION_CACHE_SCHEMA_VERSION) {
            return CachedSections(
                items = filterSectionCache(envelope.items),
                savedAtMs = envelope.savedAtMs,
                schemaVersion = envelope.schemaVersion
            )
        }

        val type = object : TypeToken<List<HomeLaneSection>>() {}.type
        val cachedSections = FileCacheManager.getAsync<List<HomeLaneSection>>(cacheKey, type).orEmpty()
        return CachedSections(
            items = filterSectionCache(cachedSections),
            savedAtMs = 0L,
            schemaVersion = 0
        )
    }

    suspend fun writeSections(cacheKey: String, sections: List<HomeLaneSection>) {
        FileCacheManager.putAsync(
            cacheKey,
            SectionCacheEnvelope(
                savedAtMs = System.currentTimeMillis(),
                items = sections
            )
        )
    }

    private fun filterSectionCache(sections: List<HomeLaneSection>): List<HomeLaneSection> {
        return sections.filter { it.items.isNotEmpty() || it.timelineDays.isNotEmpty() }
    }
}
