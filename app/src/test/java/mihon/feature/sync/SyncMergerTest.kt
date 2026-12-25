package mihon.feature.sync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SyncMergerTest {

    @Test
    fun mergesCategoriesMangaMetadataAndChapterProgressDeterministically() {
        val local = SatsuSyncSnapshot(
            updatedAt = 100L,
            categories = listOf(SyncedCategory("Action", order = 0, flags = 1L)),
            library = listOf(
                SyncedManga(
                    sourceId = "1",
                    url = "/m/op",
                    title = "One Piece",
                    favorite = true,
                    updatedAt = 100L,
                    categories = listOf("Action"),
                    chapters = listOf(
                        SyncedChapter(
                            url = "/c/1",
                            name = "Ch 1",
                            read = true,
                            bookmark = false,
                            lastPageRead = 53,
                            lastReadAt = 100L,
                            readDurationMs = 60_000L,
                        ),
                    ),
                ),
            ),
        )
        val remote = SatsuSyncSnapshot(
            updatedAt = 200L,
            categories = listOf(
                SyncedCategory("action", order = 2, flags = 9L),
                SyncedCategory("Favorites", order = 1, flags = 0L),
            ),
            library = listOf(
                SyncedManga(
                    sourceId = "1",
                    url = "/m/op",
                    title = "One Piece",
                    coverUrl = "https://cdn.example/op.jpg",
                    favorite = true,
                    updatedAt = 200L,
                    categories = listOf("Favorites"),
                    chapters = listOf(
                        SyncedChapter(
                            url = "/c/1",
                            name = "Chapter 1",
                            read = false,
                            bookmark = true,
                            lastPageRead = 12,
                            lastReadAt = 150L,
                            readDurationMs = 15_000L,
                        ),
                        SyncedChapter(
                            url = "/c/2",
                            name = "Ch 2",
                            read = false,
                            bookmark = false,
                            lastPageRead = 7,
                            lastReadAt = 200L,
                            readDurationMs = 5_000L,
                        ),
                    ),
                ),
            ),
        )

        val merged = SyncMerger.merge(local, remote)
        assertEquals(200L, merged.updatedAt)
        assertEquals(listOf("Action", "Favorites"), merged.categories.map { it.name })
        assertEquals(1, merged.library.size)
        val op = merged.library[0]
        assertEquals("https://cdn.example/op.jpg", op.coverUrl)
        assertEquals(listOf("Favorites"), op.categories)
        assertEquals(2, op.chapters.size)
        assertTrue(op.chapters[0].read)
        assertTrue(op.chapters[0].bookmark)
        assertEquals(53, op.chapters[0].lastPageRead)
        assertEquals(150L, op.chapters[0].lastReadAt)
        assertEquals(60_000L, op.chapters[0].readDurationMs)
        assertEquals(7, op.chapters[1].lastPageRead)
    }
}
