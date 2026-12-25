package mihon.feature.sync

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Optional client-side AES-256-GCM encryption with PBKDF2-HMAC-SHA256 key derivation.
 * Ciphertext format: "v1:<base64(salt[16] + iv[12] + ciphertext+tag)>"
 */
object SyncCrypto {
    private const val PREFIX = "v1:"
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val ITERATIONS = 120_000

    private val random = SecureRandom()

    fun encrypt(plaintext: String, passphrase: String): String {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val sealed = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(salt.size + iv.size + sealed.size)
        System.arraycopy(salt, 0, combined, 0, salt.size)
        System.arraycopy(iv, 0, combined, salt.size, iv.size)
        System.arraycopy(sealed, 0, combined, salt.size + iv.size, sealed.size)
        return PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    fun decrypt(payload: String, passphrase: String): String {
        require(payload.startsWith(PREFIX)) { "Unsupported encrypted payload format" }
        val combined = Base64.getDecoder().decode(payload.removePrefix(PREFIX))
        require(combined.size > SALT_BYTES + IV_BYTES) { "Encrypted payload truncated" }
        val salt = combined.copyOfRange(0, SALT_BYTES)
        val iv = combined.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
        val sealed = combined.copyOfRange(SALT_BYTES + IV_BYTES, combined.size)
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(sealed), Charsets.UTF_8)
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }
}
