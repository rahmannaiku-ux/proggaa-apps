package com.prooggaa.app.ui

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The sign-in token (encrypted with a key that never leaves the phone) and this install's id. */
class Session(context: Context) {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)

    val deviceId: String = prefs.getString("device", null) ?: newDeviceId().also {
        prefs.edit().putString("device", it).apply()
    }

    var token: String?
        get() = prefs.getString("token", null)?.let { runCatching { decrypt(it) }.getOrNull() }
        set(value) {
            prefs.edit().putString("token", value?.let(::encrypt)).apply()
        }

    /** Mentors and admins use the website inside the app. */
    var webMode: Boolean
        get() = prefs.getBoolean("webMode", false)
        set(value) = prefs.edit().putBoolean("webMode", value).apply()

    /** The token was taken over from the web view and the server hasn't accepted it yet. */
    var fromWeb: Boolean
        get() = prefs.getBoolean("fromWeb", false)
        set(value) = prefs.edit().putBoolean("fromWeb", value).apply()

    var migrated: Boolean
        get() = prefs.getBoolean("migrated", false)
        set(value) = prefs.edit().putBoolean("migrated", value).apply()

    private fun newDeviceId(): String =
        ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as SecretKey?)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(MODE).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        }
        return String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }

    private companion object {
        const val ALIAS = "proggaa_session"
        const val MODE = "AES/GCM/NoPadding"
    }
}
