package mihon.feature.engine

import android.content.Context
import app.cash.quickjs.QuickJs
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json

interface QuickJsHostBridge {
    fun requestSync(requestJson: String): String
}

interface JsEngineExecutor {
    suspend fun validateAndResolve(rawJson: String): String
    suspend fun invoke(definitionJson: String, method: String, argsJson: String): String
}

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class QuickJsEngineExecutor(
    private val context: Context,
    private val hostBridge: EngineHostBridge,
    private val json: Json,
) : JsEngineExecutor {

    private val permits = Semaphore(permits = 4)

    private suspend fun execute(block: (QuickJs) -> String): String = withTimeout(45_000L) {
        permits.withPermit {
            withContext(Dispatchers.IO) { createEngine().use(block) }
        }
    }

    private val bundleScript: String by lazy {
        context.assets.open("satsu-engine.iife.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun createEngine(): QuickJs {
        val js = QuickJs.create()
        try {
            js.set("__satsuHost", QuickJsHostBridge::class.java, hostBridge)
            js.evaluate(bundleScript, "satsu-engine.iife.js")
            js.evaluate(
                """
            globalThis.__satsuRequestAdapter = {
              requestSync: function(req) {
                var raw = __satsuHost.requestSync(JSON.stringify(req));
                var result = JSON.parse(raw);
                if (result.errorKind) throw {kind: result.errorKind, message: result.message};
                return result;
              }
            };
                """.trimIndent(),
                "satsu-adapter.js",
            )
            return js
        } catch (error: Throwable) {
            js.close()
            throw error
        }
    }

    override suspend fun validateAndResolve(rawJson: String): String = execute { js ->
        val escaped = json.encodeToString(kotlinx.serialization.serializer<String>(), rawJson)
        val script = """
                    (function() {
                      try {
                        var raw = JSON.parse($escaped);
                        var resolved = MangaEngine.resolveDefinition(raw, MangaEngine.bundledTemplates);
                        MangaEngine.validateDefinition(resolved);
                        return JSON.stringify({ ok: true, value: resolved });
                      } catch (e) {
                        return JSON.stringify({
                          ok: false,
                          error: { kind: e && e.kind ? e.kind : 'definition', message: String(e && e.message ? e.message : e) }
                        });
                      }
                    })();
        """.trimIndent()
        js.evaluate(script, "validate.js") as String
    }

    override suspend fun invoke(definitionJson: String, method: String, argsJson: String): String =
        execute { js ->
            val defLit = json.encodeToString(kotlinx.serialization.serializer<String>(), definitionJson)
            val methodLit = json.encodeToString(kotlinx.serialization.serializer<String>(), method)
            val argsLit = json.encodeToString(kotlinx.serialization.serializer<String>(), argsJson)
            val script = """
                        (function() {
                          try {
                            var def = JSON.parse($defLit);
                            var resolved = MangaEngine.resolveDefinition(def, MangaEngine.bundledTemplates);
                            var bridge = MangaEngine.createSyncBridge([resolved], globalThis.__satsuRequestAdapter);
                            var args = JSON.parse($argsLit);
                            return MangaEngine.invokeSyncJson(bridge, JSON.stringify({
                              sourceId: resolved.id,
                              method: $methodLit,
                              args: args
                            }));
                          } catch (e) {
                            return JSON.stringify({
                              ok: false,
                              error: { kind: e && e.kind ? e.kind : 'parse', message: String(e && e.message ? e.message : e) }
                            });
                          }
                        })();
            """.trimIndent()
            js.evaluate(script, "invoke.js") as String
        }
}
