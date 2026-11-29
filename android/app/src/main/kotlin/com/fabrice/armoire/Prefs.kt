package com.fabrice.armoire

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Réglages persistants : URL du serveur et clé API.
 * Volontairement minimal (SharedPreferences), pas de DataStore ni de Room.
 */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.getSharedPreferences("armoire_reglages", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = sp.getString(KEY_URL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_URL
        set(value) {
            sp.edit { putString(KEY_URL, normaliserUrl(value)) }
        }

    var apiKey: String
        get() = sp.getString(KEY_KEY, "") ?: ""
        set(value) {
            sp.edit { putString(KEY_KEY, value.trim()) }
        }

    val estConfigure: Boolean get() = apiKey.isNotBlank()

    fun enregistrer(url: String, cle: String) {
        sp.edit {
            putString(KEY_URL, normaliserUrl(url))
            putString(KEY_KEY, cle.trim())
        }
    }

    companion object {
        const val DEFAULT_URL = "http://192.168.0.191:8807"
        private const val KEY_URL = "server_url"
        private const val KEY_KEY = "api_key"

        fun normaliserUrl(raw: String): String {
            var u = raw.trim()
            if (u.isBlank()) return DEFAULT_URL
            if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) {
                u = "http://$u"
            }
            return u.trimEnd('/')
        }
    }
}
