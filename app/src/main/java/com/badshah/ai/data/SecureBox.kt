package com.badshah.ai.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts the API key with the Android Keystore (AES-GCM) instead of keeping it as plain text in SharedPreferences.
 * The Keystore sometimes fails on some OEM phones, so every step is in try/catch and,
 * on failure, the plain value is saved with a "p:" prefix so the key is never lost.
 */
object SecureBox {
    private const val ALIAS = "badshah_key_v1"
    private const val PROVIDER = "AndroidKeyStore"
    private const val ENC = "e:"
    private const val PLAIN = "p:"

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun seal(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, secretKey())
            val iv = c.iv
            val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
            ENC + Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
        } catch (e: Exception) {
            PLAIN + plain
        }
    }

    fun open(stored: String): String {
        if (stored.isEmpty()) return ""
        return try {
            when {
                stored.startsWith(PLAIN) -> stored.removePrefix(PLAIN)
                stored.startsWith(ENC) -> {
                    val parts = stored.removePrefix(ENC).split(":")
                    if (parts.size != 2) return ""
                    val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                    val ct = Base64.decode(parts[1], Base64.NO_WRAP)
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
                    String(c.doFinal(ct), Charsets.UTF_8)
                }
                else -> stored            // purana (v1.2) plain key: migrate ho jayegi agle save par
            }
        } catch (e: Exception) {
            ""                            // decrypt failed (e.g. backup restore): the user will be asked to log in again
        }
    }
}
