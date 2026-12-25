package mihon.feature.sync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SyncCryptoTest {

    @Test
    fun encryptsAndDecryptsRoundTripWithUniqueSalts() {
        val plaintext = """{"schema":"satsu-sync/v1","library":[{"title":"Yotsuba&!"}]}"""
        val a = SyncCrypto.encrypt(plaintext, "correct-horse-battery-staple")
        val b = SyncCrypto.encrypt(plaintext, "correct-horse-battery-staple")
        assertTrue(a.startsWith("v1:"))
        assertNotEquals(a, b)
        assertEquals(plaintext, SyncCrypto.decrypt(a, "correct-horse-battery-staple"))
        assertEquals(plaintext, SyncCrypto.decrypt(b, "correct-horse-battery-staple"))
    }

    @Test
    fun rejectsWrongPassphraseOrTamperedPayload() {
        val cipher = SyncCrypto.encrypt("secret-library", "my-passphrase")
        assertThrows(Exception::class.java) {
            SyncCrypto.decrypt(cipher, "wrong-passphrase")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SyncCrypto.decrypt("plain:not-encrypted", "my-passphrase")
        }
    }
}
