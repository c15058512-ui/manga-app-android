package mihon.feature.sync

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import mihon.feature.membership.Membership
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.domain.category.model.NewCategory
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.time.Instant

internal val syncJson = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
    explicitNulls = false
}

@Serializable
private data class Session(val token: String, val userId: String, val expiresAt: Long)

internal class SyncHttpError(val code: Int) : Exception("HTTP $code")

internal fun retryable(error: Throwable) = error is IOException ||
    (error is SyncHttpError && (error.code == 429 || error.code in 500..599))

internal fun validatedServer(raw: String): String {
    val value = raw.trim().trimEnd('/')
    val url = requireNotNull(value.toHttpUrlOrNull())
    require(
        value.startsWith("https://", ignoreCase = true) && url.isHttps &&
            url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null,
    )
    return url.toString().trimEnd('/')
}

internal fun deletionRequest(server: String, token: String): Request {
    require(token.isNotBlank())
    return Request.Builder().url("${validatedServer(server)}/v1/sync/account")
        .header("Authorization", "Bearer $token").delete().build()
}

internal fun verifyDeletion(code: Int, body: String) {
    if (code != 200) throw SyncHttpError(code)
    require(syncJson.parseToJsonElement(body).jsonObject["deleted"] == JsonPrimitive(true))
}

internal fun parseSnapshot(value: String): SatsuSyncSnapshot {
    val snapshot = syncJson.decodeFromString<SatsuSyncSnapshot>(value)
    require(snapshot.schema == SYNC_SCHEMA_VERSION)
    return snapshot
}

@Inject
@SingleIn(AppScope::class)
class CloudSyncManager(
    private val syncPreferences: SyncPreferences,
    private val networkHelper: NetworkHelper,
    private val context: Context,
    internal val secrets: SyncSecretStore,
    private val mangaRepository: MangaRepository,
    private val chapterRepository: ChapterRepository,
    private val categoryRepository: CategoryRepository,
    private val historyRepository: HistoryRepository,
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    val isEligible: Boolean
        get() = Membership.state.value.member == true || BuildConfig.DEBUG

    private val mutex = Mutex()
    private val ledgerFile get() = File(context.filesDir, "satsu-sync-state/ledger.json")
    private val client by lazy {
        networkHelper.client.newBuilder()
            .followRedirects(false)
            .cookieJar(okhttp3.CookieJar.NO_COOKIES)
            .cache(null)
            .apply {
                interceptors().clear()
                networkInterceptors().clear()
            }
            .build()
    }

    private fun accountKey(server: String, token: String): String {
        val user = secrets.accountUserId.ifBlank { "manual:$token" }
        return MessageDigest.getInstance("SHA-256").digest("$server\u0000$user".toByteArray()).toHexString()
    }

    private suspend fun <T> serialized(action: suspend () -> T): Result<T> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                Result.success(action())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    suspend fun syncNow(): SyncResult = serialized {
        check(isEligible)
        val server = validatedServer(syncPreferences.serverUrl.get())
        val token = secrets.bearerToken.trim()
        require(token.isNotBlank())
        val phrase = secrets.passphrase
        check(!secrets.hasPassphrase || phrase.isNotBlank())
        val ledger = SyncLedger.load(ledgerFile, accountKey(server, token))
        val request = Request.Builder().url("$server/v1/sync/state").header("Authorization", "Bearer $token")
        val remote = client.newCall(request.get().build()).execute().use {
            if (!it.isSuccessful) throw SyncHttpError(it.code)
            syncJson.decodeFromString<SyncRemoteState>(it.body.string())
        }
        var merged = SyncMerger.merge(exportLocalSnapshot(ledger), decodeSnapshot(remote, phrase))
        var version = remote.version
        for (attempt in 0..1) {
            val body = SyncPutRequest(
                baseVersion = version,
                deviceId = syncPreferences.deviceId(),
                encrypted = phrase.isNotBlank(),
                payload = encodeSnapshot(merged, phrase),
            )
            val encoded = syncJson.encodeToString(SyncPutRequest.serializer(), body)
            val put = request.put(encoded.toRequestBody(jsonMediaType))
            val response = client.newCall(put.build()).execute().use { res ->
                if (res.code == 409 && attempt == 0) {
                    val conflict = syncJson.decodeFromString<SyncConflictResponse>(res.body.string())
                    val latest = requireNotNull(conflict.server)
                    version = latest.version
                    merged = SyncMerger.merge(merged, decodeSnapshot(latest, phrase))
                    null
                } else {
                    if (!res.isSuccessful) throw SyncHttpError(res.code)
                    syncJson.decodeFromString<SyncPutResponse>(res.body.string())
                }
            } ?: continue
            check(response.ok)
            val pending = applySnapshotLocally(merged)
            SyncLedger(ledger.accountKey, merged.library.associateBy(SyncMerger::mangaKey), pending).save(ledgerFile)
            syncPreferences.lastSyncTime.set(System.currentTimeMillis())
            syncPreferences.lastSyncVersion.set(response.version)
            return@serialized SyncResult(ok = true, version = response.version)
        }
        throw SyncHttpError(409)
    }.getOrElse { error ->
        val message = when {
            error is SyncHttpError && error.code in listOf(401, 403) -> R.string.cloud_sync_reauth
            retryable(error) -> R.string.cloud_sync_transient
            else -> R.string.cloud_sync_check_settings
        }
        SyncResult(ok = false, message = context.getString(message), retryable = retryable(error))
    }

    suspend fun deleteCloudAccount(): Result<Unit> = serialized {
        val req = deletionRequest(syncPreferences.serverUrl.get(), secrets.bearerToken.trim())
        client.newCall(req).execute().use { verifyDeletion(it.code, it.body.string()) }
        clearLocal()
    }

    suspend fun signOutLocally(): Result<Unit> = serialized { clearLocal() }

    private fun clearLocal() {
        syncPreferences.autoSyncEnabled.set(false)
        syncPreferences.lastSyncTime.set(0L)
        syncPreferences.lastSyncVersion.set(0)
        secrets.clear()
        Membership.logOut()
        SyncLedger.clear(ledgerFile)
    }

    suspend fun saveManualSession(server: String, token: String): Result<Unit> = serialized {
        val url = validatedServer(server)
        require(token.isNotBlank())
        clearLocal()
        syncPreferences.serverUrl.set(url)
        secrets.saveSession(token.trim(), "", 0)
    }

    suspend fun savePassphrase(value: String) = serialized {
        require(value.isEmpty() || value.isNotBlank())
        secrets.savePassphrase(value)
    }

    suspend fun exchangeIdentityToken(provider: String, idToken: String, purpose: String = "sync"): Result<Unit> =
        serialized {
            require(idToken.isNotBlank() && purpose in listOf("sync", "delete"))
            val server = validatedServer(syncPreferences.serverUrl.get())
            val body = buildJsonObject {
                put("provider", provider)
                put("idToken", idToken.trim())
                put("purpose", purpose)
            }
            val req = Request.Builder().url("$server/v1/auth/verify")
                .post(body.toString().toRequestBody(jsonMediaType)).build()
            val session = client.newCall(req).execute().use {
                if (it.code != 200) throw SyncHttpError(it.code)
                syncJson.decodeFromString<Session>(it.body.string())
            }
            require(session.token.isNotBlank() && session.userId.isNotBlank() && session.expiresAt > 0L)
            if (secrets.accountUserId != session.userId) clearLocal()
            secrets.saveSession(session.token, session.userId, session.expiresAt)
            if (purpose == "sync") Membership.logIn(session.userId)
        }

    private fun decodeSnapshot(remote: SyncRemoteState, passphrase: String): SatsuSyncSnapshot? {
        val payload = remote.payload ?: return null
        val plaintext = if (remote.encrypted) {
            require(passphrase.isNotBlank()) { "Passphrase required to decrypt cloud snapshot" }
            SyncCrypto.decrypt(payload, passphrase)
        } else {
            payload
        }
        return parseSnapshot(plaintext)
    }

    private fun encodeSnapshot(snapshot: SatsuSyncSnapshot, passphrase: String): String {
        val plaintext = syncJson.encodeToString(SatsuSyncSnapshot.serializer(), snapshot)
        return if (passphrase.isNotBlank()) SyncCrypto.encrypt(plaintext, passphrase) else plaintext
    }

    private suspend fun exportLocalSnapshot(ledger: SyncLedger): SatsuSyncSnapshot {
        val categories = categoryRepository.getAll()
        val favorites = mangaRepository.getFavorites()
        val favIds = favorites.map { it.id }
        val catsByManga = if (favIds.isNotEmpty()) categoryRepository.getCategoriesByMangaIds(favIds) else emptyMap()
        val chaptersByManga = if (favIds.isNotEmpty()) chapterRepository.getChaptersByMangaIds(favIds) else emptyMap()
        val historyByManga = if (favIds.isNotEmpty()) historyRepository.getHistoryByMangaIds(favIds) else emptyMap()

        val syncedCategories = categories
            .filter { !it.isSystemCategory }
            .mapIndexed { idx, cat ->
                SyncedCategory(name = cat.name, order = idx, flags = cat.flags)
            }

        val syncedLibrary = favorites.map { manga ->
            val key = "${manga.source}::${manga.url.trim()}"
            val tracked = ledger.library[key]?.chapters.orEmpty().mapTo(hashSetOf()) { it.url }
            val historyMap = historyByManga[manga.id].orEmpty().associateBy { it.chapterId }
            val chapters = chaptersByManga[manga.id].orEmpty()
                .filter { ch ->
                    ch.url.trim() in tracked || ch.read || ch.bookmark ||
                        ch.lastPageRead > 0 || historyMap.containsKey(ch.id)
                }
                .map { ch ->
                    val hist = historyMap[ch.id]
                    SyncedChapter(
                        url = ch.url,
                        name = ch.name,
                        read = ch.read,
                        bookmark = ch.bookmark,
                        lastPageRead = ch.lastPageRead,
                        lastReadAt = hist?.readAt?.toEpochMilliseconds() ?: 0L,
                        readDurationMs = hist?.readDuration ?: 0L,
                    )
                }
            val mangaCats = catsByManga[manga.id].orEmpty().filter { !it.isSystemCategory }.map { it.name }
            SyncedManga(
                sourceId = manga.source.toString(),
                url = manga.url,
                title = manga.title,
                coverUrl = manga.thumbnailUrl,
                favorite = manga.favorite,
                updatedAt = manga.favoriteAt?.toEpochMilliseconds() ?: manga.lastUpdate?.toEpochMilliseconds() ?: 0L,
                categories = mangaCats,
                chapters = chapters,
            )
        }
        val now = System.currentTimeMillis()
        return SatsuSyncSnapshot(
            schema = SYNC_SCHEMA_VERSION,
            updatedAt = now,
            categories = syncedCategories,
            library = ledger.export(syncedLibrary, now),
        )
    }

    private suspend fun applySnapshotLocally(snapshot: SatsuSyncSnapshot): Map<String, List<SyncedChapter>> {
        val pending = mutableMapOf<String, List<SyncedChapter>>()
        val existingCats = categoryRepository.getAll()
            .filter { !it.isSystemCategory }
            .associateBy { SyncMerger.normalizeCategory(it.name) }
            .toMutableMap()

        val newCats = snapshot.categories
            .filter { SyncMerger.normalizeCategory(it.name) !in existingCats }
            .map { NewCategory(name = it.name, flags = it.flags) }
        if (newCats.isNotEmpty()) {
            categoryRepository.insertAll(newCats)
            categoryRepository.getAll()
                .filter { !it.isSystemCategory }
                .forEach { existingCats[SyncMerger.normalizeCategory(it.name)] = it }
        }

        for (item in snapshot.library) {
            val sourceId = item.sourceId.toLongOrNull() ?: continue
            val existing = mangaRepository.getMangaByUrlAndSourceId(item.url, sourceId)
            val mangaId = if (existing != null) {
                if (item.favorite != existing.favorite) {
                    val changed = mangaRepository.update(
                        MangaUpdate(existing.id) {
                            favoriteAt = if (item.favorite) {
                                Instant.fromEpochMilliseconds(item.updatedAt.coerceAtLeast(1L))
                            } else {
                                null
                            }
                        },
                    )
                    check(changed)
                }
                existing.id
            } else if (item.favorite) {
                val created = Manga.create().copy(
                    source = sourceId,
                    url = item.url,
                    title = item.title,
                    thumbnailUrl = item.coverUrl,
                    favoriteAt = Instant.fromEpochMilliseconds(item.updatedAt.coerceAtLeast(1L)),
                )
                mangaRepository.insertNetworkManga(listOf(created)).firstOrNull()?.id ?: continue
            } else {
                continue
            }

            val catIds = item.categories.mapNotNull { existingCats[SyncMerger.normalizeCategory(it)]?.id }.distinct()
            mangaRepository.setMangaCategories(mangaId, catIds)
            val missing = applyChapters(mangaId, item.chapters)
            if (missing.isNotEmpty()) pending[SyncMerger.mangaKey(item)] = missing
        }
        return pending
    }

    suspend fun applyPendingChapters(manga: Manga) {
        serialized {
            if (!ledgerFile.exists()) return@serialized
            val token = secrets.bearerToken
            if (token.isBlank()) return@serialized
            val server = validatedServer(syncPreferences.serverUrl.get())
            val ledger = SyncLedger.load(ledgerFile, accountKey(server, token))
            val key = "${manga.source}::${manga.url.trim()}"
            val pending = ledger.pendingChapters[key] ?: return@serialized
            val missing = applyChapters(manga.id, pending)
            if (missing.size != pending.size) {
                val remaining = ledger.pendingChapters.toMutableMap()
                if (missing.isEmpty()) remaining.remove(key) else remaining[key] = missing
                ledger.copy(pendingChapters = remaining).save(ledgerFile)
            }
        }.getOrElse { return }
    }

    private suspend fun applyChapters(mangaId: Long, chapters: List<SyncedChapter>): List<SyncedChapter> {
        val missing = mutableListOf<SyncedChapter>()
        val updates = mutableListOf<ChapterUpdate>()
        for (ch in chapters) {
            val local = chapterRepository.getChapterByUrlAndMangaId(ch.url, mangaId)
            if (local == null) {
                missing += ch
                continue
            }
            if (local.read != ch.read || local.bookmark != ch.bookmark || local.lastPageRead != ch.lastPageRead) {
                updates += ChapterUpdate(local.id) {
                    read = ch.read
                    bookmark = ch.bookmark
                    lastPageRead = ch.lastPageRead
                }
            }
            if (ch.lastReadAt > 0L) {
                historyRepository.upsertSyncedHistory(
                    local.id,
                    Instant.fromEpochMilliseconds(ch.lastReadAt),
                    ch.readDurationMs,
                )
            }
        }
        if (updates.isNotEmpty()) chapterRepository.updateAll(updates)
        return missing
    }
}
