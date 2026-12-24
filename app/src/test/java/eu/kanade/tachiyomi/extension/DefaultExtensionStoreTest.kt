package eu.kanade.tachiyomi.extension

import eu.kanade.tachiyomi.data.backup.models.backupExtensionStoreMapper
import eu.kanade.tachiyomi.data.backup.restore.restorers.ExtensionStoreRestorer
import eu.kanade.tachiyomi.extension.model.Extension
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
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
    fun `retained preview store is only fetched if the mirror fails on upgrade`() = runTest {
        repository.seedDefaultStore(placeholder, seeded)
        repository.seedDefaultStore(mirror, seeded)
        val primary = stores.getValue(mirror)
        val backup = stores.getValue(fallback)
        val listing = mockk<Extension.Available> { every { store } returns primary }
        coEvery { repository.fetchExtensions(listOf(primary)) } returns listOf(listing)

        assertEquals(listOf(listing), repository.fetchStoreListings(mirror))
        coVerify(exactly = 0) { repository.fetchExtensions(listOf(backup)) }
    }

    @Test
    fun `unavailable mirror falls back without adding a permanent store`() = runTest {
        repository.seedDefaultStore(mirror, seeded)
        val primary = stores.getValue(mirror)
        val listing = mockk<Extension.Available>()
        coEvery { repository.fetchExtensions(listOf(primary)) } returns emptyList()
        coEvery { repository.fetchExtensions(match { it.single().indexUrl == fallback }) } returns listOf(listing)

        assertEquals(listOf(listing), repository.fetchStoreListings(mirror))
        assertEquals(setOf(mirror), stores.keys)
    }

    @Test
    fun `removing the mirror does not trigger a fallback request`() = runTest {
        repository.seedDefaultStore(mirror, seeded)
        repository.remove(mirror)
        coEvery { repository.fetchExtensions(emptyList()) } returns emptyList()

        assertTrue(repository.fetchStoreListings(mirror).isEmpty())
        coVerify(exactly = 1) { repository.fetchExtensions(any()) }
    }

    @Test
    fun `configured installs seed only the mirror`() = runTest {
        repository.seedDefaultStore(mirror, seeded)
        assertEquals(setOf(mirror), stores.keys)
    }
}
