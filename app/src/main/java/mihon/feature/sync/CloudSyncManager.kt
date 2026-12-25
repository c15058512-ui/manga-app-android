package mihon.feature.sync

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import mihon.feature.membership.Membership
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.domain.category.model.NewCategory
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import java.io.IOException
import kotlin.time.Instant

@Inject
@SingleIn(AppScope::class)
class CloudSyncManager(
    private val syncPreferences: SyncPreferences,
    private val networkHelper: NetworkHelper,
    private val json: Json,
    private val mangaRepository: MangaRepository,
    private val chapterRepository: ChapterRepository,
    private val categoryRepository: CategoryRepository,
    private val historyRepository: HistoryRepository,
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    val isEligible: Boolean
        get() = Membership.state.value.member == true || BuildConfig.DEBUG

    suspend fun syncNow(): SyncResult = withContext(Dispatchers.IO) {
        if (!isEligible) {
            return@withContext SyncResult(ok = false, message = "Satsu Pro required")
        }
        val baseUrl = syncPreferences.serverUrl.get().trim().trimEnd('/')
        val token = syncPreferences.bearerToken.get().trim()
        if (baseUrl.isEmpty() || !baseUrl.startsWith("https://")) {
            return@withContext SyncResult(ok = false, message = "Sync URL must use HTTPS")
        }
        if (token.isEmpty()) {
            return@withContext SyncResult(ok = false, message = "Missing session token")
        }
        val passphrase = syncPreferences.passphrase.get()

        runCatching {
            val remote = fetchRemoteState(baseUrl, token)
            val remoteSnapshot = decodeSnapshot(remote, passphrase)
            val localSnapshot = exportLocalSnapshot()
            val merged = SyncMerger.merge(localSnapshot, remoteSnapshot)
            applySnapshotLocally(merged)

            val encodedPayload = encodeSnapshot(merged, passphrase)
            val putBody = SyncPutRequest(
                baseVersion = remote.version,
                deviceId = syncPreferences.deviceId(),
                platform = "android",
                encrypted = passphrase.isNotBlank(),
                payload = encodedPayload,
            )
            val response = putRemoteState(baseUrl, token, putBody, passphrase, merged)
            syncPreferences.lastSyncTime.set(System.currentTimeMillis())
            syncPreferences.lastSyncVersion.set(response.version)
            SyncResult(ok = true, version = response.version)
        }.getOrElse { err ->
            SyncResult(ok = false, message = err.message ?: "Sync failed")
        }
    }

    suspend fun deleteCloudAccount(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = syncPreferences.serverUrl.get().trim().trimEnd('/')
            val token = syncPreferences.bearerToken.get().trim()
            if (baseUrl.startsWith("https://") && token.isNotEmpty()) {
                val req = Request.Builder()
                    .url("$baseUrl/v1/sync/account")
                    .header("Authorization", "Bearer $token")
                    .delete()
                    .build()
                networkHelper.client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful && res.code != 404) {
                        throw IOException("HTTP ${res.code}")
                    }
                }
            }
            syncPreferences.bearerToken.set("")
            syncPreferences.autoSyncEnabled.set(false)
            syncPreferences.lastSyncTime.set(0L)
            syncPreferences.lastSyncVersion.set(0)
        }
    }

    private fun fetchRemoteState(baseUrl: String, token: String): SyncRemoteState {
        val req = Request.Builder()
            .url("$baseUrl/v1/sync/state")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return networkHelper.client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("GET state failed (HTTP ${res.code})")
            json.decodeFromString<SyncRemoteState>(res.body.string())
        }
    }

    private suspend fun putRemoteState(
        baseUrl: String,
        token: String,
        initial: SyncPutRequest,
        passphrase: String,
        localMerged: SatsuSyncSnapshot,
    ): SyncPutResponse {
        val req = Request.Builder()
            .url("$baseUrl/v1/sync/state")
            .header("Authorization", "Bearer $token")
            .put(json.encodeToString(SyncPutRequest.serializer(), initial).toRequestBody(jsonMediaType))
            .build()
        return networkHelper.client.newCall(req).execute().use { res ->
            when {
                res.isSuccessful -> json.decodeFromString<SyncPutResponse>(res.body.string())
                res.code == 409 -> {
                    val conflict = json.decodeFromString<SyncConflictResponse>(res.body.string())
                    val server = conflict.server ?: throw IOException("Conflict without server state")
                    val serverSnap = decodeSnapshot(server, passphrase)
                    val reMerged = SyncMerger.merge(localMerged, serverSnap)
                    applySnapshotLocally(reMerged)
                    val retryReqBody = initial.copy(
                        baseVersion = server.version,
                        payload = encodeSnapshot(reMerged, passphrase),
                    )
                    val retryReq = Request.Builder()
                        .url("$baseUrl/v1/sync/state")
                        .header("Authorization", "Bearer $token")
                        .put(
                            json.encodeToString(SyncPutRequest.serializer(), retryReqBody).toRequestBody(jsonMediaType),
                        )
                        .build()
                    networkHelper.client.newCall(retryReq).execute().use { retryRes ->
                        if (!retryRes.isSuccessful) throw IOException("Retry PUT failed (HTTP ${retryRes.code})")
                        json.decodeFromString<SyncPutResponse>(retryRes.body.string())
                    }
                }
                else -> throw IOException("PUT state failed (HTTP ${res.code})")
            }
        }
    }

    private fun decodeSnapshot(remote: SyncRemoteState, passphrase: String): SatsuSyncSnapshot? {
        val payload = remote.payload ?: return null
        val plaintext = if (remote.encrypted) {
            require(passphrase.isNotBlank()) { "Passphrase required to decrypt cloud snapshot" }
            SyncCrypto.decrypt(payload, passphrase)
        } else {
            payload
        }
        return json.decodeFromString<SatsuSyncSnapshot>(plaintext)
    }

    private fun encodeSnapshot(snapshot: SatsuSyncSnapshot, passphrase: String): String {
        val plaintext = json.encodeToString(SatsuSyncSnapshot.serializer(), snapshot)
        return if (passphrase.isNotBlank()) SyncCrypto.encrypt(plaintext, passphrase) else plaintext
    }

    private suspend fun exportLocalSnapshot(): SatsuSyncSnapshot {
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
            val historyMap = historyByManga[manga.id].orEmpty().associateBy { it.chapterId }
            val chapters = chaptersByManga[manga.id].orEmpty()
                .filter { ch -> ch.read || ch.bookmark || ch.lastPageRead > 0 || historyMap.containsKey(ch.id) }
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
        return SatsuSyncSnapshot(
            schema = SYNC_SCHEMA_VERSION,
            updatedAt = System.currentTimeMillis(),
            categories = syncedCategories,
            library = syncedLibrary,
        )
    }

    private suspend fun applySnapshotLocally(snapshot: SatsuSyncSnapshot) {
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
                if (item.favorite && !existing.favorite) {
                    mangaRepository.update(
                        MangaUpdate(existing.id) {
                            favoriteAt = Instant.fromEpochMilliseconds(item.updatedAt.coerceAtLeast(1L))
                        },
                    )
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

            if (item.categories.isNotEmpty()) {
                val catIds = item.categories.mapNotNull { existingCats[SyncMerger.normalizeCategory(it)]?.id }
                if (catIds.isNotEmpty()) {
                    mangaRepository.setMangaCategories(mangaId, catIds)
                }
            }

            val chapterUpdates = mutableListOf<ChapterUpdate>()
            for (ch in item.chapters) {
                val localCh = chapterRepository.getChapterByUrlAndMangaId(ch.url, mangaId) ?: continue
                val mergedRead = localCh.read || ch.read
                val mergedBookmark = localCh.bookmark || ch.bookmark
                val mergedPage = maxOf(localCh.lastPageRead, ch.lastPageRead)
                if (mergedRead != localCh.read || mergedBookmark != localCh.bookmark ||
                    mergedPage != localCh.lastPageRead
                ) {
                    chapterUpdates += ChapterUpdate(localCh.id) {
                        read = mergedRead
                        bookmark = mergedBookmark
                        lastPageRead = mergedPage
                    }
                }
                if (ch.lastReadAt > 0L) {
                    historyRepository.upsertHistory(
                        HistoryUpdate(
                            chapterId = localCh.id,
                            readAt = Instant.fromEpochMilliseconds(ch.lastReadAt),
                            sessionReadDuration = ch.readDurationMs,
                        ),
                    )
                }
            }
            if (chapterUpdates.isNotEmpty()) {
                chapterRepository.updateAll(chapterUpdates)
            }
        }
    }
}
