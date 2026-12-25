package eu.kanade.tachiyomi.data.api

import tachiyomi.core.common.preference.PreferenceStore
import java.security.SecureRandom

class LocalApiPreferences(
    private val preferenceStore: PreferenceStore,
) {
    fun enabled() = preferenceStore.getBoolean("local_api_enabled", false)

    fun port() = preferenceStore.getString("local_api_port", DEFAULT_PORT.toString())

    fun authToken() = preferenceStore.getString("local_api_auth_token", "")

    fun allowWrite() = preferenceStore.getBoolean("local_api_allow_write", false)

    fun parsedPort(): Int = port().get().trim().toIntOrNull()?.takeIf { it in 1024..65535 } ?: DEFAULT_PORT

    @Synchronized
    fun ensureAuthToken(): String {
        val current = authToken().get().trim()
        if (current.isNotEmpty()) return current
        return regenerateAuthToken()
    }

    @Synchronized
    fun regenerateAuthToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        authToken().set(token)
        return token
    }

    companion object {
        const val DEFAULT_PORT = 8765
    }
}
