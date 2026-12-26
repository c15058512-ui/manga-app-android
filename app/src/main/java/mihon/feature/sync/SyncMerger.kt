package mihon.feature.sync

import java.util.Locale

/**
 * Pure deterministic CRDT-style merger for satsu-sync/v1 snapshots.
 * Mirrors cloud-sync/src/merge.mjs and app-ios/Sources/Sync/SyncMerger.swift.
 */
object SyncMerger {
    fun normalizeCategory(name: String): String = name.trim().lowercase(Locale.ROOT)

    fun mangaKey(item: SyncedManga): String = "${item.sourceId.trim()}::${item.url.trim()}"

    internal fun categoryNames(names: List<String>) =
        names.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()

    fun merge(local: SatsuSyncSnapshot, remote: SatsuSyncSnapshot?): SatsuSyncSnapshot {
        val categories = (local.categories + remote?.categories.orEmpty())
            .map { it.copy(name = it.name.trim()) }
            .filter { it.name.isNotEmpty() }
            .groupBy { normalizeCategory(it.name) }
            .values.map { it.minWith(compareBy(SyncedCategory::order, SyncedCategory::name, SyncedCategory::flags)) }
            .sortedWith(compareBy({ it.order }, { normalizeCategory(it.name) }, { it.name }))

        val library = (local.library + remote?.library.orEmpty())
            .filter { it.sourceId.isNotBlank() && it.url.isNotBlank() }
            .map { item ->
                item.copy(
                    sourceId = item.sourceId.trim(),
                    url = item.url.trim(),
                    title = item.title.trim(),
                    coverUrl = item.coverUrl?.takeIf { it.isNotEmpty() },
                    categories = categoryNames(item.categories),
                    categoriesUpdatedAt = item.categoriesUpdatedAt.takeIf { it > 0 } ?: item.updatedAt,
                )
            }
            .groupBy(::mangaKey).toSortedMap().values.map { items ->
                val metadata = items.maxWith(
                    compareBy(
                        { it.updatedAt },
                        { it.favorite },
                        { it.title },
                        { it.coverUrl.orEmpty() },
                        { it.sourceId },
                    ),
                )
                val assignment = items.maxWith(
                    compareBy({ it.categoriesUpdatedAt }, { it.categories.joinToString("\u0000") }),
                )
                metadata.copy(
                    categories = assignment.categories,
                    categoriesUpdatedAt = assignment.categoriesUpdatedAt,
                    chapters = mergeChapters(items.flatMap { it.chapters }),
                )
            }
        return SatsuSyncSnapshot(
            updatedAt = maxOf(local.updatedAt, remote?.updatedAt ?: 0L),
            categories = categories,
            library = library,
        )
    }

    internal fun mergeChapters(chapters: List<SyncedChapter>): List<SyncedChapter> =
        chapters.filter { it.url.isNotBlank() }
            .map {
                it.copy(url = it.url.trim(), name = it.name.trim(), stateUpdatedAt = it.stateUpdatedAt.coerceAtLeast(0))
            }
            .groupBy { it.url }.toSortedMap().values.map { entries ->
                val timestamp = entries.maxOf { it.stateUpdatedAt }
                val state = entries.filter { it.stateUpdatedAt == timestamp }
                val name = entries.filter { it.name.isNotBlank() }
                    .maxWithOrNull(compareBy({ maxOf(it.lastReadAt, it.stateUpdatedAt) }, { it.name }))?.name.orEmpty()
                SyncedChapter(
                    url = entries.first().url,
                    name = name,
                    read = state.any { it.read },
                    bookmark = state.any { it.bookmark },
                    lastPageRead = state.maxOf { it.lastPageRead },
                    lastReadAt = entries.maxOf { it.lastReadAt },
                    readDurationMs = entries.maxOf { it.readDurationMs },
                    stateUpdatedAt = timestamp,
                )
            }
}
