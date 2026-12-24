package eu.kanade.domain.extension.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import mihon.domain.extension.model.ContentWarning
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore

class GetExtensionsByTypeTest {
    @Test
    fun `returning to the same catalogue after disabling NSFW hides those extensions`() = runTest {
        val preferences = SourcePreferences(InMemoryPreferenceStore())
        val warnings = preferences.enabledContentWarnings
        warnings.set(warnings.get() + ContentWarning.NSFW)
        val extension = Extension.Available(
            name = "Test",
            pkgName = "test",
            versionName = "1",
            versionCode = 1,
            libVersion = 1.6,
            lang = "en",
            contentWarning = ContentWarning.NSFW,
            sources = listOf(Extension.Available.Source(1, "en", "Test", "")),
            apkUrl = "",
            iconUrl = "",
            store = mockk(relaxed = true),
        )
        val manager = mockk<ExtensionManager> {
            every { loadedExtensionsFlow } returns flowOf(emptyList())
            every { notLoadedExtensionsFlow } returns flowOf(emptyList())
            every { availableExtensionsFlow } returns MutableStateFlow(listOf(extension))
        }
        val catalogue = GetExtensionsByType(preferences, manager).subscribe()
        assertEquals(ContentWarning.NSFW, catalogue.first().available.single().contentWarning)

        warnings.set(warnings.get() - ContentWarning.NSFW)
        assertTrue(catalogue.first().available.isEmpty())
    }
}
