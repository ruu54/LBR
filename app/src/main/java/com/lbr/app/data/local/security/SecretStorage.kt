package com.lbr.app.data.local.security

/**
 * Abstracted encrypted secret store so API keys never live in plain DataStore,
 * Room SQLite, diagnostic exports, or Gemini Live tool access.
 */
interface SecretStorage {
    fun putSecret(key: String, value: String)
    fun getSecret(key: String): String?
    fun deleteSecret(key: String)
    fun hasSecret(key: String): Boolean

    companion object {
        const val KEY_GEMINI_API = "gemini_api_key"
        const val KEY_MAPS_API = "maps_api_key"
    }
}

class InMemorySecretStorage : SecretStorage {
    private val map = mutableMapOf<String, String>()

    override fun putSecret(key: String, value: String) {
        if (value.isBlank()) {
            map.remove(key)
        } else {
            map[key] = value.trim()
        }
    }

    override fun getSecret(key: String): String? = map[key]

    override fun deleteSecret(key: String) {
        map.remove(key)
    }

    override fun hasSecret(key: String): Boolean = !map[key].isNullOrBlank()
}
