package mihon.feature.ads

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChapterBreaksTest {
    @Test
    fun `opening reloading skipping and going back do not count as forward breaks`() {
        val breaks = ChapterBreaks()
        fun visit(id: Long) = breaks.advance(id, id + 1, true, 1_000_000, 0)

        for (id in listOf(1L, 1L, 3L, 2L, 3L, 4L)) assertFalse(visit(id))
        assertTrue(visit(5))
        breaks.shown()
        assertFalse(visit(6))
    }

    @Test
    fun `both the chapter limit and persisted time limit must pass`() {
        val breaks = ChapterBreaks()
        for (id in 1L..5L) assertFalse(breaks.advance(id, id + 1, true, 699_999, 100_000))
        assertFalse(breaks.advance(6, 7, false, 700_000, 100_000))
        assertTrue(breaks.advance(7, null, true, 700_000, 100_000))
    }
}
