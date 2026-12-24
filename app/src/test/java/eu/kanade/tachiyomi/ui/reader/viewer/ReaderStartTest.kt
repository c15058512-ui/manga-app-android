package eu.kanade.tachiyomi.ui.reader.viewer

import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerItems
import eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonItems
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import tachiyomi.domain.chapter.model.Chapter

class ReaderStartTest {
    private val first = chapter(1)
    private val second = chapter(2)
    private val start = ViewerChapters(first, null, second)

    @Test
    fun `new readers scroll vertically through pages and into the next chapter by default`() {
        val preferences = ReaderPreferences(InMemoryPreferenceStore())
        val mode = ReadingMode.fromPreference(preferences.defaultReadingMode.get())
        assertEquals(ReadingMode.WEBTOON, mode)
        assertEquals(ReadingMode.Direction.Vertical, mode.direction)

        val webtoon = WebtoonItems()
        webtoon.setChapters(start, preferences.alwaysShowChapterTransition.get())
        val pages = requireNotNull(first.pages) + requireNotNull(second.pages)
        assertEquals(pages, webtoon.items.filterIsInstance<ReaderPage>())
    }

    @Test
    fun `a saved right-to-left mode still advances from page one with a right swipe`() {
        val store = InMemoryPreferenceStore(
            sequenceOf(InMemoryPreference("pref_default_reading_mode_key", initialData = 2, defaultValue = 2)),
        )
        val preferences = ReaderPreferences(store)
        val mode = ReadingMode.fromPreference(preferences.defaultReadingMode.get())
        assertEquals(ReadingMode.RIGHT_TO_LEFT, mode)
        val pager = PagerItems(isReversed = mode == ReadingMode.RIGHT_TO_LEFT)
        assertNull(pager.setChapters(start, preferences.alwaysShowChapterTransition.get(), 0).position)
        val pages = requireNotNull(first.pages)
        assertSame(pages[0], pager.items.last())
        assertSame(pages[1], pager.items[pager.items.lastIndex - 1])
    }

    @Test
    fun `other pagers and scrolling readers start on the first real page`() {
        for (force in listOf(false, true)) {
            val pager = PagerItems(isReversed = false)
            assertNull(pager.setChapters(start, force, 0).position)
            val webtoon = WebtoonItems()
            webtoon.setChapters(start, force)
            val page = requireNotNull(first.pages).first()
            assertSame(page, pager.items.first())
            assertSame(page, webtoon.items.first())
        }
    }

    @Test
    fun `real previous chapters remain reachable and the end screen stays available`() {
        val end = ViewerChapters(second, first, null)
        val items = viewerItems(end, forceTransition = true)
        assertSame(first, items.filterIsInstance<ChapterTransition.Prev>().single().to)
        assertTrue(items.last() is ChapterTransition.Next)

        val seamless = viewerItems(end, forceTransition = false)
        assertTrue(seamless.none { it is ChapterTransition.Prev })
        assertSame(requireNotNull(first.pages).last(), seamless[1])

        first.state = ReaderChapter.State.Wait
        val pending = viewerItems(end, forceTransition = false)
        assertSame(first, (pending.first() as ChapterTransition.Prev).to)
    }

    private fun chapter(number: Long): ReaderChapter {
        val chapter = ReaderChapter(Chapter.create().copy(id = number, number = number.toString()))
        chapter.state = ReaderChapter.State.Loaded(List(2) { ReaderPage(it).apply { this.chapter = chapter } })
        return chapter
    }
}
