package eu.kanade.tachiyomi.data.api

import tachiyomi.core.common.preference.PreferenceStore

class LocalApiPreferences(
    private val preferenceStore: PreferenceStore,
) {
    fun enabled() = preferenceStore.getBoolean("local_api_enabled", false)

    fun port() = preferenceStore.getString("local_api_port", DEFAULT_PORT.toString())

    fun authToken() = preferenceStore.getString("local_api_auth_token", "")

    fun parsedPort(): Int = port().get().trim().toIntOrNull()?.takeIf { it in 1024..65535 } ?: DEFAULT_PORT

    companion object {
        const val DEFAULT_PORT = 8765
    }
}
