package eu.kanade.tachiyomi.extension

import eu.kanade.tachiyomi.data.backup.models.backupExtensionStoreMapper
import eu.kanade.tachiyomi.data.backup.restore.restorers.ExtensionStoreRestorer
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.repository.ExtensionStoreRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore

class DefaultExtensionStoreTest {
    private val placeholder = "https://raw.githubusercontent.com/<owner>/manga-repo/repo/index.json"
    private val mirror = placeholder.replace("<owner>", "example")
    private val fallback = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.json"
    private val seeded = InMemoryPreferenceStore().getString("seeded_store_url")
    private val stores = mutableMapOf<String, ExtensionStore>()
    private val repository = mockk<ExtensionStoreRepository> {
        coEvery { getAll() } answers { stores.values.toList() }
        coEvery { upsert(any()) } answers {
            val store = firstArg<ExtensionStore>()
            stores[store.indexUrl] = store
        }
        coEvery { remove(any()) } answers {
            stores.remove(firstArg<String>())
        }
    }

    @Test
    fun `preview seeds only Keiyoushi and respects removal across upgrades`() = runTest {
        repository.seedDefaultStore(placeholder, seeded)
        assertEquals(setOf(fallback), stores.keys)
        assertEquals("Keiyoushi", stores.getValue(fallback).name)

        repository.remove(fallback)
        repository.seedDefaultStore(placeholder, seeded)
        repository.seedDefaultStore(mirror, seeded)
        assertTrue(stores.isEmpty())
    }

    @Test
    fun `preview upgrade removes only the old placeholder and backup cannot restore it`() = runTest {
        repository.seedDefaultStore(placeholder, seeded)
        val refreshed = stores.getValue(fallback).copy(name = "Updated name")
        val legacy = refreshed.copy(indexUrl = placeholder, name = "Manga Reader")
        repository.upsert(refreshed)
        repository.upsert(legacy)
        seeded.set(placeholder)

        repository.seedDefaultStore(placeholder, seeded)
        ExtensionStoreRestorer(repository)(backupExtensionStoreMapper(legacy))
        assertEquals(listOf(refreshed), stores.values.toList())
        assertEquals(fallback, seeded.get())

        repository.seedDefaultStore(mirror, seeded)
        assertEquals(setOf(fallback, mirror), stores.keys)
        assertEquals("Manga Reader", stores.getValue(mirror).name)
    }

    @Test
    fun `retiring a placeholder leaves a deleted fallback absent`() = runTest {
        repository.seedDefaultStore(placeholder, seeded)
        repository.upsert(stores.getValue(fallback).copy(indexUrl = placeholder))
        repository.remove(fallback)
        seeded.set(placeholder)

        repository.seedDefaultStore(placeholder, seeded)
        assertTrue(stores.isEmpty())
    }

    @Test
    fun `configured installs seed only the mirror`() = runTest {
        repository.seedDefaultStore(mirror, seeded)
        assertEquals(setOf(mirror), stores.keys)
    }
}
