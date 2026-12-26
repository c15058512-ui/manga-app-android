package mihon.feature.engine

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class DeclarativeSourceTest {

    private val json = Json { ignoreUnknownKeys = true }

    private val sampleDef = """
        {
          "version": "0.1",
          "id": "demo-en",
          "name": "Demo EN",
          "language": "en",
          "baseUrl": "https://demo.example",
          "mihonId": "123456789",
          "nsfw": false,
          "supportsLatest": true,
          "imageHeaders": { "Referer": "{baseUrl}/" },
          "operations": {
            "search": { "filters": { "order": ["popular", "latest"] } }
          }
        }
    """.trimIndent()

    @Test
    fun parsesPackAndMapsPopularSearchDetailsAndPages() = runTest {
        val fakeExecutor = object : JsEngineExecutor {
            override suspend fun validateAndResolve(rawJson: String) = rawJson
            override suspend fun invoke(definitionJson: String, method: String, argsJson: String): String =
                when (method) {
                    "popularPage" -> """
                        {"ok":true,"value":{"items":[{"title":"Alpha","url":"https://demo.example/m/1","cover":"https://demo.example/c.jpg"}],"hasNextPage":true}}
                    """.trimIndent()
                    "searchPage" -> """
                        {"ok":true,"value":{"items":[{"title":"Beta","url":"https://demo.example/m/2","cover":"https://demo.example/b.jpg"}],"hasNextPage":false}}
                    """.trimIndent()
                    "series" -> """
                        {"ok":true,"value":{"title":"Alpha","url":"https://demo.example/m/1","cover":"https://demo.example/c.jpg","description":"Plot","author":"Jane","status":"ongoing","genres":["Action","Sci-Fi"],"chapters":[{"name":"Ch 1","url":"https://demo.example/c/1","number":"1","date":"2026-01-05"}]}}
                    """.trimIndent()
                    "pages" -> """
                        {"ok":true,"value":["https://demo.example/p1.jpg","https://demo.example/p2.jpg"]}
                    """.trimIndent()
                    else -> """{"ok":false,"error":{"kind":"input","message":"unknown"}}"""
                }
        }

        val pack = DeclarativeSource.parsePack(sampleDef, json)
        val source = DeclarativeSource(pack, fakeExecutor, json, mockk())
        assertEquals(123456789L, source.id)
        assertEquals(1, source.getFilterList().size)

        val popular = source.getPopularManga(1)
        assertEquals(1, popular.mangas.size)
        assertEquals("Alpha", popular.mangas[0].title)
        assertTrue(popular.hasNextPage)

        val search = source.getSearchManga(1, "beta", FilterList())
        assertEquals("Beta", search.mangas[0].title)

        val update = source.getMangaUpdate(SManga.create().apply { url = "/m/1" }, emptyList(), true, true)
        val manga = update.manga()
        val chapters = update.chapters()
        assertEquals("Jane", manga.author)
        assertEquals(SManga.ONGOING, manga.status)
        assertEquals(listOf("Action", "Sci-Fi"), manga.genres)
        assertEquals(1, chapters.size)
        assertEquals("1", chapters[0].number)

        val pages = source.getPageList(SChapter.create().apply { url = "/c/1" })
        assertEquals(2, pages.size)
        assertEquals("https://demo.example/p1.jpg", pages[0].imageUrl)
    }

    @Test
    fun translatesChallengeAndRateLimitErrors() = runTest {
        val pack = DeclarativeSource.parsePack(sampleDef, json)
        val challengeSource = DeclarativeSource(
            pack,
            object : JsEngineExecutor {
                override suspend fun validateAndResolve(rawJson: String) = rawJson
                override suspend fun invoke(definitionJson: String, method: String, argsJson: String) =
                    """{"ok":false,"error":{"kind":"challenge","message":"HTTP 403","status":403}}"""
            },
            json,
            mockk(),
        )
        val err = assertThrows<EngineException> { val _ = challengeSource.getPopularManga(1) }
        assertEquals("challenge", err.kind)
        assertEquals(403, err.status)
        assertTrue(err.message!!.contains("WebView"))
    }
}
