package eu.kanade.tachiyomi.extension

import mihon.data.extension.repository.ExtensionStoreRepositoryImpl
import mihon.domain.extension.model.ExtensionStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ExtensionSecurityTest {
    private val keyA = "a".repeat(64)
    private val keyB = "b".repeat(64)

    private fun store(name: String, key: String) = ExtensionStore(
        indexUrl = "https://raw.githubusercontent.com/c15058512-ui/manga-repo/repo/index.json",
        name = name,
        badgeLabel = "MR",
        signingKey = key,
        contact = ExtensionStore.Contact("https://github.com/c15058512-ui/manga-repo", null),
        isLegacy = false,
        extensionListUrl = null,
        iconUrl = null,
    )

    @Test
    fun `refresh rejects silent signingKey rotation while allowing benign metadata updates`() {
        val existing = store("Manga Reader", keyA)
        val tampered = store("Attacker Repo", keyB)
        assertNull(ExtensionStoreRepositoryImpl.protectSigningKey(existing, tampered))

        val benign = store("Manga Reader v2", keyA)
        val accepted = ExtensionStoreRepositoryImpl.protectSigningKey(existing, benign)
        assertNotNull(accepted)
        assertEquals("Manga Reader v2", accepted?.name)

        val unpinned = store("Unpinned", "NO_SIGNING_KEY")
        assertEquals(keyB, ExtensionStoreRepositoryImpl.protectSigningKey(unpinned, tampered)?.signingKey)
    }
}
