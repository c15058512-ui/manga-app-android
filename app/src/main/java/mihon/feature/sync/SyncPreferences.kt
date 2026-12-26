package mihon.feature.sync

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.BuildConfig
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import java.util.UUID

@Inject
@SingleIn(AppScope::class)
class SyncPreferences(
    private val preferenceStore: PreferenceStore,
) {
    val serverUrl =
        preferenceStore.getString(Preference.appStateKey("satsu_sync_server_url"), BuildConfig.SYNC_BASE_URL)
    val autoSyncEnabled = preferenceStore.getBoolean(Preference.appStateKey("satsu_sync_auto_enabled"), false)
    val lastSyncTime = preferenceStore.getLong(Preference.appStateKey("satsu_sync_last_time"), 0L)
    val lastSyncVersion = preferenceStore.getInt(Preference.appStateKey("satsu_sync_last_version"), 0)
    private val storedDeviceId = preferenceStore.getString(Preference.appStateKey("satsu_sync_device_id"), "")

    init {
        migrateState(preferenceStore.getString("satsu_sync_server_url"), serverUrl)
        migrateState(preferenceStore.getBoolean("satsu_sync_auto_enabled"), autoSyncEnabled)
        migrateState(preferenceStore.getLong("satsu_sync_last_time"), lastSyncTime)
        migrateState(preferenceStore.getInt("satsu_sync_last_version"), lastSyncVersion)
        migrateState(preferenceStore.getString("satsu_sync_device_id"), storedDeviceId)
    }

    private fun <T> migrateState(legacy: Preference<T>, target: Preference<T>) {
        if (!legacy.isSet()) return
        if (!target.isSet()) target.set(legacy.get())
        legacy.delete()
    }

    internal fun migrateLegacySecrets(save: (String, String) -> Unit) {
        val token = preferenceStore.getString("satsu_sync_bearer_token")
        val phrase = preferenceStore.getString("satsu_sync_passphrase")
        if (!token.isSet() && !phrase.isSet()) return
        try {
            save(token.get(), phrase.get())
        } finally {
            token.delete()
            phrase.delete()
        }
    }

    fun deviceId(): String {
        val current = storedDeviceId.get()
        if (current.isNotBlank()) return current
        val generated = "android-${UUID.randomUUID()}"
        storedDeviceId.set(generated)
        return generated
    }
}
