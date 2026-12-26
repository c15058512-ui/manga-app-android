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

    @Test
    fun equalTimestampsCommuteAfterNormalization() {
        val a = SyncedManga(" 1 ", " /series ", " A ", favorite = false, updatedAt = 90, categories = listOf(" Z "))
        val b = a.copy(title = "B", favorite = true, categories = listOf("A"))
        val left = SatsuSyncSnapshot(
            categories = listOf(SyncedCategory(" art ", 2), SyncedCategory("Art", 2, 4)),
            library = listOf(a.copy(chapters = listOf(SyncedChapter(" c ", "First", read = true)))),
        )
        val right = SatsuSyncSnapshot(
            categories = listOf(SyncedCategory("Art", 2, 1)),
            library = listOf(b.copy(chapters = listOf(SyncedChapter("c", "Second", bookmark = true)))),
        )
        val result = SyncMerger.merge(left, right)
        assertEquals(result, SyncMerger.merge(right, left))
        assertEquals(listOf(SyncedCategory("Art", 2, 1)), result.categories)
        val manga = result.library.single()
        assertTrue(manga.favorite)
        assertEquals("B", manga.title)
        assertEquals(listOf("Z"), manga.categories)
        assertEquals(SyncedChapter("c", "Second", read = true, bookmark = true), manga.chapters.single())
    }

    @Test
    fun newerTombstoneAndIndependentResetsWin() {
        val read =
            SyncedChapter("c", read = true, bookmark = true, lastPageRead = 7, lastReadAt = 55, stateUpdatedAt = 30)
        val old = SyncedManga("1", "m", updatedAt = 50, categories = listOf("A"), chapters = listOf(read))
        val removed = old.copy(favorite = false, updatedAt = 70, categoriesUpdatedAt = 50)
        val reset = old.copy(
            categories = emptyList(),
            categoriesUpdatedAt = 80,
            chapters = listOf(SyncedChapter("c", stateUpdatedAt = 60)),
        )
        val a = SatsuSyncSnapshot(library = listOf(removed))
        val b = SatsuSyncSnapshot(library = listOf(reset))
        val result = SyncMerger.merge(a, b)
        assertEquals(result, SyncMerger.merge(b, a))
        val merged = result.library.single()
        assertTrue(!merged.favorite && merged.categories.isEmpty())
        assertEquals(80L, merged.categoriesUpdatedAt)
        assertEquals(SyncedChapter("c", lastReadAt = 55, stateUpdatedAt = 60), merged.chapters.single())
    }
}
