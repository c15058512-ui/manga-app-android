package eu.kanade.domain.source.service

import mihon.domain.extension.model.ContentWarning
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import tachiyomi.domain.manga.model.ContentRating

class SourcePreferencesTest {
    @Test
    fun `new installs hide NSFW extensions and filter installed extensions by default`() {
        val preferences = SourcePreferences(InMemoryPreferenceStore())

        assertEquals(setOf(ContentWarning.SAFE, ContentWarning.MIXED), preferences.enabledContentWarnings.get())
        assertEquals(ContentRating.Teen, preferences.maxContentRating.get())
        assertTrue(preferences.applyContentWarningsToInstalled.get())
    }

    @Test
    fun `saved warning choices do not raise an unset rating on restart`() {
        val warnings = ContentWarning.entries.toSet()
        val store = InMemoryPreferenceStore(
            sequenceOf(InMemoryPreference("enabled_content_warnings", warnings, emptySet())),
        )
        val preferences = SourcePreferences(store)

        assertEquals(warnings, preferences.enabledContentWarnings.get())
        assertEquals(ContentRating.Teen, preferences.maxContentRating.get())
    }

    @Test
    fun `a saved rating takes precedence over the default`() {
        val store = InMemoryPreferenceStore(
            sequenceOf(InMemoryPreference("max_content_rating", ContentRating.Everyone, ContentRating.Teen)),
        )

        assertEquals(ContentRating.Everyone, SourcePreferences(store).maxContentRating.get())
    }
}
