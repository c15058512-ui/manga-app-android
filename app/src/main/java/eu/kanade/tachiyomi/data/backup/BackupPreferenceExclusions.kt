package eu.kanade.tachiyomi.data.backup

import tachiyomi.core.common.preference.Preference

internal object BackupPreferenceExclusions {
    private val prefixes = listOf("satsu_sync_", "satsu_sentry_").flatMap {
        listOf(it, Preference.appStateKey(it), Preference.privateKey(it))
    }

    fun isExcluded(key: String) = prefixes.any(key::startsWith)
}
