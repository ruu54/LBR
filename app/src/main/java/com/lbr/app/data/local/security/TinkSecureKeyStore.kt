package com.lbr.app.data.local.security

import android.content.Context
import android.util.Base64
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hardware-backed Tink AES-256-GCM encrypted key store using Android Keystore.
 * Stores only Base64 ciphertext in private SharedPreferences.
 */
@Singleton
class TinkSecureKeyStore @Inject constructor(
    @ApplicationContext private val context: Context
) : SecretStorage {

    private val prefs by lazy {
        context.getSharedPreferences(VALUES_PREF_NAME, Context.MODE_PRIVATE)
    }

    private val aead: Aead? by lazy { initAead() }

    private fun initAead(): Aead? = runCatching {
        AeadConfig.register()
        val keysetHandle = AndroidKeysetManager.Builder()
            .withSharedPref(context, KEYSET_NAME, KEYSET_PREF_NAME)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
        keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }.getOrElse {
        // Recover cleanly if a device restore invalidated the Android Keystore master key
        runCatching {
            context.getSharedPreferences(KEYSET_PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply()
            context.getSharedPreferences(VALUES_PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply()
            AeadConfig.register()
            val handle = AndroidKeysetManager.Builder()
                .withSharedPref(context, KEYSET_NAME, KEYSET_PREF_NAME)
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri(MASTER_KEY_URI)
                .build()
                .keysetHandle
            handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        }.getOrNull()
    }

    override fun putSecret(key: String, value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            deleteSecret(key)
            return
        }
        val cipher = aead ?: return
        val encrypted = cipher.encrypt(
            trimmed.toByteArray(StandardCharsets.UTF_8),
            key.toByteArray(StandardCharsets.UTF_8)
        )
        val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        prefs.edit().putString(key, encoded).apply()
    }

    override fun getSecret(key: String): String? {
        val encoded = prefs.getString(key, null) ?: return null
        val cipher = aead ?: return null
        return runCatching {
            val encrypted = Base64.decode(encoded, Base64.NO_WRAP)
            val plain = cipher.decrypt(encrypted, key.toByteArray(StandardCharsets.UTF_8))
            String(plain, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    override fun deleteSecret(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun hasSecret(key: String): Boolean = !prefs.getString(key, null).isNullOrBlank()

    companion object {
        private const val KEYSET_NAME = "lbr_tink_keyset"
        private const val KEYSET_PREF_NAME = "lbr_tink_keyset_prefs"
        private const val VALUES_PREF_NAME = "lbr_secure_keys"
        private const val MASTER_KEY_URI = "android-keystore://lbr_master_key"
    }
}
