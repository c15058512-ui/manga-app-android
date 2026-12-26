package mihon.feature.sync

import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

class SyncBackupExclusionTest {
    private val forbidden = listOf(
        "satsu_sync_bearer_token",
        "satsu_sync_passphrase",
        "satsu_sync_server_url",
        "satsu_sync_device_id",
        "satsu_sync_auto_enabled",
        "satsu_sync_last_time",
        "satsu_sentry_crash_reporting",
    ).flatMap { listOf(it, Preference.privateKey(it), Preference.appStateKey(it)) }

    @Test
    fun defaultAutomaticAndPrivateExportsExcludeDeviceState() {
        val store = mockk<PreferenceStore>()
        every { store.getAll() } returns (forbidden + "theme").associateWith { "value" }
        val creator = PreferenceBackupCreator(mockk(), store)
        val defaults = BackupOptions()
        val automatic = BackupOptions.fromBooleanArray(defaults.asBooleanArray())
        for (options in listOf(defaults, automatic, defaults.copy(privateSettings = true))) {
            assertEquals(listOf("theme"), creator.createApp(options.privateSettings).map { it.key })
        }
    }

    @Test
    fun rejectsInjectedLegacyAndPrefixedKeysWhenRestoring() = runTest {
        val store = mockk<PreferenceStore>(relaxed = true)
        every { store.getAll() } returns emptyMap<String, Any>()
        val restorer = PreferenceRestorer(mockk(), mockk(), store)
        val injected = (forbidden + "theme").map { BackupPreference(it, StringPreferenceValue("value")) }
        restorer.restorePreferences(injected, store)
        verify(exactly = 1) { store.getString("theme").set("value") }
        forbidden.forEach { key -> verify(exactly = 0) { val _ = store.getString(key) } }
    }
}
