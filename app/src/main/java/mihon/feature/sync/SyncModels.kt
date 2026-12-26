package mihon.feature.sync

import kotlinx.serialization.Serializable

const val SYNC_SCHEMA_VERSION = "satsu-sync/v1"

@Serializable
data class SyncedCategory(
    val name: String,
    val order: Int = 0,
    val flags: Long = 0L,
)

@Serializable
data class SyncedChapter(
    val url: String,
    val name: String = "",
    val read: Boolean = false,
    val bookmark: Boolean = false,
    val lastPageRead: Int = 0,
    val lastReadAt: Long = 0L,
    val readDurationMs: Long = 0L,
    val stateUpdatedAt: Long = 0L,
)

@Serializable
data class SyncedManga(
    val sourceId: String,
    val url: String,
    val title: String = "",
    val coverUrl: String? = null,
    val favorite: Boolean = true,
    val updatedAt: Long = 0L,
    val categories: List<String> = emptyList(),
    val chapters: List<SyncedChapter> = emptyList(),
    val categoriesUpdatedAt: Long = 0L,
)

@Serializable
data class SatsuSyncSnapshot(
    val schema: String = SYNC_SCHEMA_VERSION,
    val updatedAt: Long = 0L,
    val categories: List<SyncedCategory> = emptyList(),
    val library: List<SyncedManga> = emptyList(),
)

@Serializable
data class SyncRemoteState(
    val version: Int = 0,
    val updatedAt: Long = 0L,
    val deviceId: String? = null,
    val encrypted: Boolean = false,
    val payload: String? = null,
)

@Serializable
data class SyncPutRequest(
    val baseVersion: Int,
    val deviceId: String,
    val platform: String = "android",
    val encrypted: Boolean,
    val payload: String,
)

@Serializable
data class SyncPutResponse(
    val ok: Boolean = false,
    val version: Int = 0,
    val updatedAt: Long = 0L,
    val etag: String? = null,
)

@Serializable
data class SyncConflictResponse(
    val conflict: Boolean = false,
    val server: SyncRemoteState? = null,
)

data class SyncResult(
    val ok: Boolean,
    val version: Int = 0,
    val message: String? = null,
    val retryable: Boolean = false,
)
