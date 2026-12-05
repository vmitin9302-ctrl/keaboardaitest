package io.keaboard.ai.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Шифрование секретов ключом из AndroidKeyStore (AES-256/GCM).
 *
 * В SharedPreferences лежит только IV + шифртекст. Если ключ Keystore потерян
 * (сброс данных, восстановление бэкапа), запись удаляется, чтобы приложение
 * не считало, что ключ API задан.
 */
class SecretStore(context: Context) {

    private val prefs = context.getSharedPreferences("keaboard_secrets", Context.MODE_PRIVATE)

    fun put(alias: String, value: String) {
        try {
            writeEncrypted(alias, value)
        } catch (e: GeneralSecurityException) {
            // Ключ мог быть инвалидирован: пересоздаём и пробуем ещё раз.
            resetMasterKey()
            writeEncrypted(alias, value)
        }
    }

    fun get(alias: String): String? {
        val encoded = prefs.getString(alias, null) ?: return null
        return try {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            if (payload.size < 2) {
                prefs.edit().remove(alias).apply()
                return null
            }
            val ivLength = payload[0].toInt()
            if (ivLength <= 0 || payload.size <= 1 + ivLength) {
                prefs.edit().remove(alias).apply()
                return null
            }
            val iv = payload.copyOfRange(1, 1 + ivLength)
            val ciphertext = payload.copyOfRange(1 + ivLength, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: Exception) {
            // Расшифровать нельзя — значит, ключа, которым шифровали, больше нет.
            prefs.edit().remove(alias).apply()
            null
        }
    }

    fun remove(alias: String) {
        prefs.edit().remove(alias).apply()
    }

    fun has(alias: String): Boolean = !get(alias).isNullOrEmpty()

    private fun writeEncrypted(alias: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val payload = ByteArray(1 + iv.size + ciphertext.size)
        payload[0] = iv.size.toByte()
        iv.copyInto(payload, destinationOffset = 1)
        ciphertext.copyInto(payload, destinationOffset = 1 + iv.size)
        prefs.edit().putString(alias, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
    }

    private fun resetMasterKey() {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(MASTER_ALIAS)) keyStore.deleteEntry(MASTER_ALIAS)
        } catch (e: Exception) {
            // нечего удалять — ключа и так нет
        }
    }

    @Synchronized
    private fun masterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(MASTER_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val MASTER_ALIAS = "keaboard_master"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
