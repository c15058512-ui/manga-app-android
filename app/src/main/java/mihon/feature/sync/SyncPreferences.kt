package mihon.feature.sync

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.BuildConfig
import tachiyomi.core.common.preference.PreferenceStore
import java.util.UUID

@Inject
@SingleIn(AppScope::class)
class SyncPreferences(
    preferenceStore: PreferenceStore,
) {
    val serverUrl = preferenceStore.getString("satsu_sync_server_url", BuildConfig.SYNC_BASE_URL)
    val bearerToken = preferenceStore.getString("satsu_sync_bearer_token", "")
    val passphrase = preferenceStore.getString("satsu_sync_passphrase", "")
    val autoSyncEnabled = preferenceStore.getBoolean("satsu_sync_auto_enabled", false)
    val lastSyncTime = preferenceStore.getLong("satsu_sync_last_time", 0L)
    val lastSyncVersion = preferenceStore.getInt("satsu_sync_last_version", 0)
    private val storedDeviceId = preferenceStore.getString("satsu_sync_device_id", "")

    fun deviceId(): String {
        val current = storedDeviceId.get()
        if (current.isNotBlank()) return current
        val generated = "android-${UUID.randomUUID()}"
        storedDeviceId.set(generated)
        return generated
    }
}
