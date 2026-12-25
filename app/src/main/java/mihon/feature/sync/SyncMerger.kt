package mihon.feature.sync

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Pure deterministic CRDT-style merger for satsu-sync/v1 snapshots.
 * Mirrors cloud-sync/src/merge.mjs and app-ios/Sources/Sync/SyncMerger.swift.
 */
object SyncMerger {
    fun normalizeCategory(name: String): String = name.trim().lowercase(Locale.ROOT)

    fun mangaKey(item: SyncedManga): String = "${item.sourceId.trim()}::${item.url.trim()}"

    fun merge(local: SatsuSyncSnapshot, remote: SatsuSyncSnapshot?): SatsuSyncSnapshot {
        if (remote == null) return local

        val categories = linkedMapOf<String, SyncedCategory>()
        (local.categories + remote.categories).forEach { cat ->
            val key = normalizeCategory(cat.name)
            if (key.isEmpty()) return@forEach
            val prev = categories[key]
            categories[key] = if (prev == null) {
                cat.copy(name = cat.name.trim())
            } else {
                SyncedCategory(
                    name = prev.name,
                    order = min(prev.order, cat.order),
                    flags = if (prev.order <= cat.order) prev.flags else cat.flags,
                )
            }
        }
        val mergedCategories = categories.values.sortedWith(compareBy({ it.order }, { it.name }))

        val mangaMap = linkedMapOf<String, SyncedManga>()
        local.library.forEach { mangaMap[mangaKey(it)] = it }
        remote.library.forEach { item ->
            val key = mangaKey(item)
            val prev = mangaMap[key]
            if (prev == null) {
                mangaMap[key] = item
            } else {
                val winner = if (item.updatedAt > prev.updatedAt) item else prev
                val loser = if (winner === item) prev else item
                mangaMap[key] = SyncedManga(
                    sourceId = winner.sourceId.trim(),
                    url = winner.url.trim(),
                    title = winner.title.ifBlank { loser.title },
                    coverUrl = winner.coverUrl ?: loser.coverUrl,
                    favorite = winner.favorite,
                    updatedAt = max(prev.updatedAt, item.updatedAt),
                    categories = winner.categories.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                    chapters = mergeChapters(prev.chapters, item.chapters),
                )
            }
        }

        val mergedLibrary = mangaMap.values.sortedBy(::mangaKey)
        return SatsuSyncSnapshot(
            schema = SYNC_SCHEMA_VERSION,
            updatedAt = max(local.updatedAt, remote.updatedAt),
            categories = mergedCategories,
            library = mergedLibrary,
        )
    }

    private fun mergeChapters(local: List<SyncedChapter>, remote: List<SyncedChapter>): List<SyncedChapter> {
        val byUrl = linkedMapOf<String, SyncedChapter>()
        (local + remote).forEach { ch ->
            if (ch.url.isBlank()) return@forEach
            val prev = byUrl[ch.url]
            byUrl[ch.url] = if (prev == null) {
                ch
            } else {
                SyncedChapter(
                    url = ch.url,
                    name = if (ch.lastReadAt >= prev.lastReadAt && ch.name.isNotBlank()) {
                        ch.name
                    } else {
                        prev.name.ifBlank { ch.name }
                    },
                    read = prev.read || ch.read,
                    bookmark = prev.bookmark || ch.bookmark,
                    lastPageRead = max(prev.lastPageRead, ch.lastPageRead),
                    lastReadAt = max(prev.lastReadAt, ch.lastReadAt),
                    readDurationMs = max(prev.readDurationMs, ch.readDurationMs),
                )
            }
        }
        return byUrl.values.sortedBy { it.url }
    }
}
