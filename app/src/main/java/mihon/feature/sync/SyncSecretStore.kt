package mihon.feature.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Inject
@SingleIn(AppScope::class)
class SyncSecretStore(context: Context, syncPreferences: SyncPreferences) {
    private val prefs = context.getSharedPreferences("satsu_sync_secrets", Context.MODE_PRIVATE)

    init {
        try {
            syncPreferences.migrateLegacySecrets { token, phrase ->
                val editor = prefs.edit()
                if (!prefs.contains(TOKEN)) editor.putString(TOKEN, encrypt(TOKEN, token))
                if (!prefs.contains(PHRASE)) editor.putString(PHRASE, encrypt(PHRASE, phrase))
                check(editor.commit())
            }
        } catch (_: Exception) {
            syncPreferences.autoSyncEnabled.set(false)
        }
    }

    val bearerToken get() = read(TOKEN)
    val passphrase get() = read(PHRASE)
    val accountUserId get() = read(USER)
    val sessionExpiresAt get() = read(EXPIRY).toLongOrNull() ?: 0L
    val hasPassphrase get() = prefs.contains(PHRASE)

    fun saveSession(token: String, userId: String, expiresAt: Long) {
        val editor = prefs.edit()
            .putString(TOKEN, encrypt(TOKEN, token))
            .putString(USER, encrypt(USER, userId))
            .putString(EXPIRY, encrypt(EXPIRY, expiresAt.toString()))
        if (accountUserId != userId || userId.isBlank()) editor.remove(PHRASE)
        check(editor.commit())
    }

    fun savePassphrase(value: String) {
        check(prefs.edit().putString(PHRASE, encrypt(PHRASE, value)).commit())
    }

    fun clear() {
        check(prefs.edit().clear().commit())
    }

    private fun read(name: String): String {
        return runCatching {
            val encoded = prefs.getString(name, null) ?: return ""
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            cipher.updateAAD(name.toByteArray())
            cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
        }.getOrDefault("")
    }

    private fun encrypt(name: String, value: String): String? {
        if (value.isEmpty()) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(name.toByteArray())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }

    @Synchronized
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }.generateKey()
    }

    private companion object {
        const val ALIAS = "satsu_sync_secret_key_v1"
        const val TOKEN = "bearerToken"
        const val PHRASE = "passphrase"
        const val USER = "accountUserId"
        const val EXPIRY = "sessionExpiresAt"
    }
}
