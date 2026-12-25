package mihon.feature.engine

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mihon.core.metro.AppCoroutineScope
import java.io.File

@Inject
@SingleIn(AppScope::class)
class SourcePackStore(
    private val context: Context,
    private val executor: JsEngineExecutor,
    private val json: Json,
    @AppCoroutineScope private val scope: CoroutineScope,
) {
    private val storageDir: File by lazy {
        File(context.filesDir, "satsu-sources").apply { mkdirs() }
    }

    private val _packsFlow = MutableStateFlow<List<InstalledSourcePack>>(emptyList())
    val packsFlow: StateFlow<List<InstalledSourcePack>> = _packsFlow.asStateFlow()

    private val _sourcesFlow = MutableStateFlow<List<DeclarativeSource>>(emptyList())
    val sourcesFlow: StateFlow<List<DeclarativeSource>> = _sourcesFlow.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            reload()
        }
    }

    fun reload() {
        val files = storageDir.listFiles { f -> f.isFile && f.extension == "json" }.orEmpty()
        val packs = files.sortedBy { it.name }.mapNotNull { file ->
            runCatching {
                DeclarativeSource.parsePack(file.readText(Charsets.UTF_8), json)
            }.getOrNull()
        }
        _packsFlow.value = packs
        _sourcesFlow.value = packs.map { DeclarativeSource(it, executor, json) }
    }

    suspend fun importJson(rawJson: String): Result<InstalledSourcePack> = withContext(Dispatchers.IO) {
        runCatching {
            val validationRaw = executor.validateAndResolve(rawJson)
            val env = json.parseToJsonElement(validationRaw).jsonObject
            if (env["ok"]?.jsonPrimitive?.booleanOrNull != true) {
                val msg = env["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: "Validation failed"
                throw IllegalArgumentException(msg)
            }
            val resolvedObj = env["value"]?.jsonObject
                ?: throw IllegalArgumentException("Missing resolved definition")
            val resolvedText = resolvedObj.toString()
            val pack = DeclarativeSource.parsePack(resolvedText, json)
            require(SAFE_ID.matches(pack.id)) { "Unsafe pack id: ${pack.id}" }
            require(pack.baseUrl.startsWith("https://")) { "Source baseUrl must use HTTPS" }
            val host = java.net.URI(pack.baseUrl).host ?: throw IllegalArgumentException("Missing host")
            require(!EngineHostSecurity.isPrivateOrLocalHost(host)) { "Private/local hosts are not allowed" }

            val target = File(storageDir, "${pack.id}.json")
            target.writeText(resolvedText, Charsets.UTF_8)
            reload()
            pack
        }
    }

    suspend fun removePack(id: String): Boolean = withContext(Dispatchers.IO) {
        if (!SAFE_ID.matches(id)) return@withContext false
        val file = File(storageDir, "$id.json")
        val deleted = file.delete()
        if (deleted) reload()
        deleted
    }

    private companion object {
        val SAFE_ID = Regex("""^[a-z][a-z0-9-]*$""")
    }
}
