package mihon.feature.sync

import kotlinx.serialization.Serializable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
internal data class SyncLedger(
    val accountKey: String,
    val library: Map<String, SyncedManga> = emptyMap(),
    val pendingChapters: Map<String, List<SyncedChapter>> = emptyMap(),
) {
    fun export(favorites: List<SyncedManga>, nowMs: Long): List<SyncedManga> {
        val current = favorites.associateBy(SyncMerger::mangaKey)
        val removed = library.filterKeys { it !in current }.values.map {
            if (it.favorite) it.copy(favorite = false, updatedAt = nowMs) else it
        }
        return removed + current.map { (key, manga) ->
            val previous = library[key]
            val categories = SyncMerger.categoryNames(manga.categories)
            val categoryTime = when {
                previous == null -> manga.updatedAt
                categories != previous.categories -> nowMs
                else -> previous.categoriesUpdatedAt
            }
            val saved = previous?.chapters.orEmpty().associateBy { it.url }
            val pending = pendingChapters[key].orEmpty()
            val pendingUrls = pending.mapTo(mutableSetOf()) { it.url }
            val chapters = manga.chapters.map { chapter ->
                val old = saved[chapter.url.trim()]
                val timestamp = when {
                    old == null || old.url in pendingUrls -> 0L
                    old.read != chapter.read || old.bookmark != chapter.bookmark ||
                        old.lastPageRead != chapter.lastPageRead -> nowMs
                    else -> old.stateUpdatedAt
                }
                chapter.copy(stateUpdatedAt = timestamp)
            }
            manga.copy(
                updatedAt = when {
                    previous == null -> manga.updatedAt
                    !previous.favorite -> nowMs
                    else -> maxOf(previous.updatedAt, manga.updatedAt)
                },
                categories = categories,
                categoriesUpdatedAt = categoryTime,
                chapters = SyncMerger.mergeChapters(chapters + pending),
            )
        }
    }

    fun save(file: File) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "ledger.tmp")
        temp.writeText(syncJson.encodeToString(serializer(), this))
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        fun load(file: File, accountKey: String): SyncLedger {
            if (file.exists()) {
                val ledger = syncJson.decodeFromString<SyncLedger>(file.readText())
                if (ledger.accountKey == accountKey) return ledger
                clear(file)
            }
            return SyncLedger(accountKey)
        }

        fun clear(file: File) {
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(File(file.parentFile, "ledger.tmp").toPath())
        }
    }
}
