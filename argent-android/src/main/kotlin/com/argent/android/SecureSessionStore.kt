package com.argent.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores session credentials encrypted with a non-exportable Android Keystore key. */
internal class SecureSessionStore(context: Context) {
    private val preferences = context.getSharedPreferences("argent-secure-session", Context.MODE_PRIVATE)

    fun deviceId(): String = preferences.getString(DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
        preferences.edit().putString(DEVICE_ID, it).apply()
    }

    fun save(accessToken: String?, refreshToken: String?) {
        if (accessToken == null || refreshToken == null) {
            preferences.edit().remove(SESSION).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal("$accessToken\n$refreshToken".toByteArray(Charsets.UTF_8))
        val packed = ByteBuffer.allocate(4 + cipher.iv.size + encrypted.size)
            .putInt(cipher.iv.size)
            .put(cipher.iv)
            .put(encrypted)
            .array()
        preferences.edit().putString(SESSION, Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }

    fun load(): Pair<String, String>? = runCatching {
        val packed = Base64.decode(preferences.getString(SESSION, null) ?: return null, Base64.NO_WRAP)
        val buffer = ByteBuffer.wrap(packed)
        val ivLength = buffer.int
        require(ivLength in 12..16 && buffer.remaining() > ivLength)
        val iv = ByteArray(ivLength).also(buffer::get)
        val encrypted = ByteArray(buffer.remaining()).also(buffer::get)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(encrypted).toString(Charsets.UTF_8)
        val separator = plain.indexOf('\n')
        require(separator > 0 && separator < plain.lastIndex)
        plain.substring(0, separator) to plain.substring(separator + 1)
    }.getOrElse {
        preferences.edit().clear().apply()
        null
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val ALIAS = "argent.session.aes.v1"
        const val SESSION = "encrypted-session"
        const val DEVICE_ID = "device-id"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
