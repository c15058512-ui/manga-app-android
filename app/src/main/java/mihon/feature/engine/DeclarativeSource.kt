package mihon.feature.engine

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale

data class InstalledSourcePack(
    val id: String,
    val name: String,
    val language: String,
    val baseUrl: String,
    val nsfw: Boolean,
    val supportsLatest: Boolean,
    val mihonId: Long?,
    val origins: List<String>,
    val originPatterns: List<String>,
    val imageCookies: String,
    val imageHeaders: Map<String, String>,
    val filters: Map<String, List<String>>,
    val resolvedDefinitionJson: String,
)

class EngineException(val kind: String, message: String, val status: Int? = null) : IOException(message)

class DeclarativeSource(
    val pack: InstalledSourcePack,
    private val executor: JsEngineExecutor,
    private val json: Json,
    private val hostBridge: EngineHostBridge,
) : HttpSource() {
    override val client: OkHttpClient by lazy {
        hostBridge.createImageClient(pack.origins, pack.originPatterns, pack.imageCookies)
    }

    override val id: Long = pack.mihonId ?: generateId(pack.name, pack.language, 1)
    override val name: String = pack.name

    @Deprecated("Use language", ReplaceWith("language"))
    override val lang: String = pack.language
    override val baseUrl: String = pack.baseUrl
    override val supportsLatest: Boolean = pack.supportsLatest

    private class EngineFilter(name: String, val key: String, val options: List<String>) :
        Filter.Select<String>(name, options.toTypedArray())

    override fun getFilterList(): FilterList {
        if (pack.filters.isEmpty()) return FilterList()
        return FilterList(
            pack.filters.map { (key, values) ->
                EngineFilter(key.replaceFirstChar { it.uppercase() }, key, values)
            },
        )
    }

    override suspend fun getPopularManga(page: Int): MangasPage {
        val value = callEngine("popularPage", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(page)) })
        return parseMangasPage(value)
    }

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val value = callEngine("latestPage", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(page)) })
        return parseMangasPage(value)
    }

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
        val filterObj = buildJsonObject {
            filters.filterIsInstance<EngineFilter>().forEach { filter ->
                filter.options.getOrNull(filter.state)?.let { put(filter.key, it) }
            }
        }
        val args = buildJsonArray {
            add(kotlinx.serialization.json.JsonPrimitive(query))
            add(kotlinx.serialization.json.JsonPrimitive(page))
            add(filterObj)
        }
        return parseMangasPage(callEngine("searchPage", args))
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val targetUrl = absoluteUrl(manga.url)
        if (!fetchDetails && !fetchChapters) {
            return SMangaUpdate(manga, chapters)
        }
        val args = buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(targetUrl)) }
        if (fetchDetails && fetchChapters) {
            val obj = callEngine("series", args).jsonObject
            return SMangaUpdate(parseDetails(manga, obj), parseChapters(obj["chapters"]?.jsonArray))
        }
        val updatedManga = if (fetchDetails) {
            parseDetails(manga, callEngine("seriesDetails", args).jsonObject)
        } else {
            manga
        }
        val updatedChapters = if (fetchChapters) {
            parseChapters(callEngine("chapters", args).jsonArray)
        } else {
            chapters
        }
        return SMangaUpdate(updatedManga, updatedChapters)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val targetUrl = absoluteUrl(chapter.url)
        val arr = callEngine("pages", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(targetUrl)) })
            .jsonArray
        return arr.map { el ->
            Page(url = targetUrl, imageUrl = el.jsonPrimitive.content)
        }
    }

    public override fun imageRequest(page: Page): Request {
        val imageUrl = page.imageUrl ?: throw IOException("Missing image URL")
        if (!EngineHostSecurity.isOriginAllowed(imageUrl, pack.origins, pack.originPatterns)) {
            throw IOException("Blocked image origin")
        }
        val builder = Headers.Builder()
        pack.imageHeaders.forEach { (k, v) ->
            if (k.lowercase(Locale.ROOT) in EngineHostBridge.FORBIDDEN_HEADERS) return@forEach
            builder.set(k, v.replace("{baseUrl}", baseUrl).replace("{url}", page.url.ifBlank { "$baseUrl/" }))
        }
        if (builder["User-Agent"] == null) {
            builder.set("User-Agent", network.defaultUserAgentProvider())
        }
        return GET(imageUrl, builder.build())
    }

    override fun getMangaUrl(manga: SManga): String = absoluteUrl(manga.url)

    override fun getChapterUrl(chapter: SChapter): String = absoluteUrl(chapter.url)

    private fun absoluteUrl(raw: String): String {
        if (raw.startsWith("https://") || raw.startsWith("http://")) return raw
        val trimmedBase = baseUrl.trimEnd('/')
        return if (raw.startsWith("/")) "$trimmedBase$raw" else "$trimmedBase/$raw"
    }

    private suspend fun callEngine(method: String, args: JsonArray): JsonElement {
        val raw = executor.invoke(pack.resolvedDefinitionJson, method, args.toString())
        val env = json.parseToJsonElement(raw).jsonObject
        val ok = env["ok"]?.jsonPrimitive?.booleanOrNull == true
        if (!ok) {
            val err = env["error"]?.jsonObject
            val kind = err?.get("kind")?.jsonPrimitive?.contentOrNull ?: "parse"
            val msg = err?.get("message")?.jsonPrimitive?.contentOrNull ?: "Source engine error"
            val status = err?.get("status")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            val friendly = when (kind) {
                "challenge" -> "Site requires verification in WebView ($msg)"
                "rate_limit" -> "Rate limited by source ($msg). Please retry shortly."
                else -> msg
            }
            throw EngineException(kind, friendly, status)
        }
        return env["value"] ?: JsonObject(emptyMap())
    }

    private fun safeCover(raw: String?): String? {
        val url = raw?.toHttpUrlOrNull() ?: return null
        return raw.takeIf {
            EngineHostSecurity.originOf(it) != null && !EngineHostSecurity.isPrivateOrLocalHost(url.host)
        }
    }

    private fun parseMangasPage(value: JsonElement): MangasPage {
        val obj = value.jsonObject
        val items = obj["items"]?.jsonArray?.mapNotNull { el ->
            val row = el.jsonObject
            val url = row["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = row["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            SManga.create().apply {
                this.url = url
                this.title = title
                this.thumbnail_url = safeCover(row["cover"]?.jsonPrimitive?.contentOrNull)
            }
        }.orEmpty()
        val hasNextPage = obj["hasNextPage"]?.jsonPrimitive?.booleanOrNull ?: false
        return MangasPage(items, hasNextPage)
    }

    private fun parseDetails(existing: SManga, obj: JsonObject): SManga {
        return existing.copy().apply {
            obj["title"]?.jsonPrimitive?.contentOrNull?.let { title = it }
            thumbnail_url = safeCover(obj["cover"]?.jsonPrimitive?.contentOrNull ?: thumbnail_url)
            obj["description"]?.jsonPrimitive?.contentOrNull?.let { description = it }
            obj["author"]?.jsonPrimitive?.contentOrNull?.let { author = it }
            val genresList = obj["genres"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            if (genresList.isNotEmpty()) {
                genres = genresList
                @Suppress("DEPRECATION")
                genre = genresList.joinToString(", ")
            }
            status = when (obj["status"]?.jsonPrimitive?.contentOrNull?.lowercase(Locale.ROOT)) {
                "ongoing" -> SManga.ONGOING
                "completed" -> SManga.COMPLETED
                "hiatus" -> SManga.ON_HIATUS
                "cancelled" -> SManga.CANCELLED
                else -> SManga.UNKNOWN
            }
            initialized = true
        }
    }

    private fun parseChapters(arr: JsonArray?): List<SChapter> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val row = el.jsonObject
            val url = row["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            SChapter.create().apply {
                this.url = url
                this.name = row["name"]?.jsonPrimitive?.contentOrNull ?: url
                val rawNum = row["number"]?.jsonPrimitive?.contentOrNull
                if (!rawNum.isNullOrBlank()) {
                    number = rawNum
                    @Suppress("DEPRECATION")
                    chapter_number = rawNum.toFloatOrNull() ?: -1f
                }
                row["scanlator"]?.jsonPrimitive?.contentOrNull?.let {
                    scanlators = listOf(it)
                    @Suppress("DEPRECATION")
                    scanlator = it
                }
                date_upload = parseIsoDate(row["date"]?.jsonPrimitive?.contentOrNull)
            }
        }
    }

    private fun parseIsoDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(raw.take(10))?.time ?: 0L
        }.getOrDefault(0L)
    }

    companion object {
        fun parsePack(resolvedJson: String, json: Json): InstalledSourcePack {
            val obj = json.parseToJsonElement(resolvedJson).jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalArgumentException("Missing id")
            val name = obj["name"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalArgumentException("Missing name")
            val language = obj["language"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalArgumentException("Missing language")
            val baseUrl = obj["baseUrl"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalArgumentException("Missing baseUrl")
            val nsfw = obj["nsfw"]?.jsonPrimitive?.booleanOrNull ?: false
            val supportsLatest = obj["supportsLatest"]?.jsonPrimitive?.booleanOrNull ?: true
            val mihonId = obj["mihonId"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
            val imageHeaders = (obj["imageHeaders"] as? JsonObject)
                ?.mapValues { it.value.jsonPrimitive.content }
                .orEmpty()
            val filters = (obj["operations"] as? JsonObject)
                ?.get("search")
                ?.let { it as? JsonObject }
                ?.get("filters")
                ?.let { it as? JsonObject }
                ?.mapValues { (_, v) -> v.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }
                .orEmpty()
            fun strings(key: String) = obj[key]?.jsonArray.orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull }
            val imageOrigins = if ("imageOrigins" in obj) strings("imageOrigins") else strings("origins")
            val (wildcards, exact) = imageOrigins.partition { it.startsWith("https://*.") }
            val baseOrigin = requireNotNull(EngineHostSecurity.originOf(baseUrl))
            return InstalledSourcePack(
                id = id,
                name = name,
                language = language,
                baseUrl = baseUrl,
                nsfw = nsfw,
                supportsLatest = supportsLatest,
                mihonId = mihonId,
                origins = (exact + baseOrigin).distinct(),
                originPatterns = (wildcards + strings("originPatterns")).distinct(),
                imageCookies = (obj["imageCookies"] ?: obj["cookies"])?.jsonPrimitive?.contentOrNull ?: "omit",
                imageHeaders = imageHeaders,
                filters = filters,
                resolvedDefinitionJson = resolvedJson,
            )
        }
    }
}
