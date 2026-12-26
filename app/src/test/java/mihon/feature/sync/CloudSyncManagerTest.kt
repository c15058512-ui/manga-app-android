package mihon.feature.sync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import javax.crypto.AEADBadTagException

class CloudSyncManagerTest {
    @Test
    fun deletionRequiresCredentialsHttpsAndPositiveConfirmation() {
        listOf("", "http://example.org", "https://", "https://example.org?x=1").forEach {
            assertThrows<IllegalArgumentException> { val _ = deletionRequest(it, "test") }
        }
        assertThrows<IllegalArgumentException> { val _ = deletionRequest("https://example.org", " ") }
        val request = deletionRequest("https://example.org/", "test")
        assertEquals("DELETE", request.method)
        assertEquals("/v1/sync/account", request.url.encodedPath)
        assertThrows<SyncHttpError> { verifyDeletion(404, """{"deleted":true}""") }
        assertThrows<IllegalArgumentException> { verifyDeletion(200, """{"deleted":false}""") }
        assertThrows<IllegalArgumentException> { verifyDeletion(200, "{}") }
        assertThrows<IllegalArgumentException> { verifyDeletion(200, """{"deleted":"true"}""") }
        verifyDeletion(200, """{"deleted":true}""")
    }

    @Test
    fun transientFailuresOnly() {
        assertTrue(retryable(IOException()))
        listOf(429, 500, 503).forEach { assertTrue(retryable(SyncHttpError(it))) }
        listOf(400, 401, 403, 404).forEach { assertFalse(retryable(SyncHttpError(it))) }
        assertFalse(retryable(AEADBadTagException()))
        assertFalse(retryable(IllegalArgumentException()))
    }

    @Test
    fun encodesSchemaAndRejectsUnsupportedPayloads() {
        val encoded = syncJson.encodeToString(SatsuSyncSnapshot.serializer(), SatsuSyncSnapshot())
        assertTrue(encoded.contains(""""schema":"satsu-sync/v1""""))
        assertEquals(SYNC_SCHEMA_VERSION, parseSnapshot(encoded).schema)
        assertThrows<IllegalArgumentException> { val _ = parseSnapshot("""{"schema":"satsu-sync/v2"}""") }
    }

    @Test
    fun ledgerPreservesPendingStateAndDetectsClears(@TempDir dir: File) {
        val file = File(dir, "ledger.json")
        val pending = SyncedChapter("p", read = true, stateUpdatedAt = 8)
        val old = SyncedManga(
            "1",
            "m",
            categories = listOf("Art"),
            categoriesUpdatedAt = 2,
            chapters = listOf(pending, SyncedChapter("c", bookmark = true)),
        )
        val key = SyncMerger.mangaKey(old)
        SyncLedger("one", mapOf(key to old), mapOf(key to listOf(pending))).save(file)
        val ledger = SyncLedger.load(file, "one")
        val tombstone = ledger.export(emptyList(), 10).single()
        assertFalse(tombstone.favorite)
        assertEquals(10L, tombstone.updatedAt)
        val local = old.copy(categories = emptyList(), chapters = listOf(SyncedChapter("c")))
        val merged = ledger.export(listOf(local), 20).single()
        assertEquals(20L, merged.categoriesUpdatedAt)
        assertTrue(merged.categories.isEmpty())
        assertEquals(20L, merged.chapters.first().stateUpdatedAt)
        assertEquals(pending, merged.chapters.last())
        val arrived = local.copy(chapters = local.chapters + SyncedChapter("p"))
        assertEquals(pending, ledger.export(listOf(arrived), 30).single().chapters.last())
        assertEquals(SyncLedger("two"), SyncLedger.load(file, "two"))
        assertFalse(file.exists())
    }
}
