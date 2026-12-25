package eu.kanade.tachiyomi.extension

import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.extension.model.Extension
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.repository.ExtensionStoreRepository
import tachiyomi.core.common.preference.Preference

private const val KEIYOUSHI_INDEX = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.json"
private const val MANGA_READER_REPO_URL = "https://github.com/c15058512-ui/manga-repo"

internal fun defaultSigningKey(): String = BuildConfig.EXTENSION_SIGNING_KEY

internal suspend fun ExtensionStoreRepository.seedDefaultStore(
    configuredIndex: String,
    seededStoreUrl: Preference<String>,
) {
    val preview = "<owner>" in configuredIndex
    val indexUrl = if (preview) KEIYOUSHI_INDEX else configuredIndex
    val previous = seededStoreUrl.get()
    if (previous == indexUrl) return
    if (previous.isNotEmpty()) {
        // Only add the configured mirror if the user kept the preview store.
        if (previous != KEIYOUSHI_INDEX && "<owner>" !in previous) return
        if (getAll().none { it.indexUrl == previous }) return
    }

    // Older previews already seeded Keiyoushi. Keep its refreshed metadata or the user's removal.
    if (!preview || previous.isEmpty()) {
        upsert(defaultStore(indexUrl))
    }
    if ("<owner>" in previous) remove(previous)
    seededStoreUrl.set(indexUrl)
}

private fun defaultStore(indexUrl: String): ExtensionStore =
    ExtensionStore(
        indexUrl = indexUrl,
        name = if (indexUrl == KEIYOUSHI_INDEX) "Keiyoushi" else "Manga Reader",
        badgeLabel = if (indexUrl == KEIYOUSHI_INDEX) "KEI" else "MR",
        signingKey = defaultSigningKey(),
        contact = ExtensionStore.Contact(
            website = if (indexUrl == KEIYOUSHI_INDEX) "https://keiyoushi.github.io" else MANGA_READER_REPO_URL,
            discord = null,
        ),
        isLegacy = false,
        extensionListUrl = null,
        iconUrl = null,
    )

internal suspend fun ExtensionStoreRepository.fetchStoreListings(configuredIndex: String): List<Extension.Available> {
    val stores = getAll()
    if (configuredIndex == KEIYOUSHI_INDEX || stores.none { it.indexUrl == configuredIndex }) {
        return fetchExtensions(stores)
    }

    val primary = stores.filterNot { it.indexUrl == KEIYOUSHI_INDEX }
    val listings = fetchExtensions(primary)
    if (listings.any { it.store.indexUrl == configuredIndex }) return listings

    val fallback = stores.firstOrNull { it.indexUrl == KEIYOUSHI_INDEX } ?: defaultStore(KEIYOUSHI_INDEX)
    return listings + fetchExtensions(listOf(fallback))
}
