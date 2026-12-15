package com.connor.health.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Machine-local app settings: the CouchDB connection and the local
 * diagnostics toggle. The connection is configured once in Settings and
 * nothing about it is baked into the build; secrets are stored
 * Keystore-encrypted at rest. The data screens stay in their
 * not-configured state until every connection field is filled in.
 *
 * SharedPreferences survive app updates, so the settings (and the encrypted
 * secret) persist across upgrades.
 */
class SettingsStore(context: Context, cipher: SecretCipher = KeystoreCipher()) {
    private val prefs = context.applicationContext
        .getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val cipher = cipher

    // ---- the CouchDB connection, entered once in Settings ----------------
    // The stored password is Keystore-encrypted; a value that fails to
    // decrypt (a restored-from-backup prefs file, a Keystore reset) reads as
    // unset, which just means the connection stays unconfigured until it is
    // entered again.
    private val _couchUrl = MutableStateFlow(prefs.getString(KEY_COUCH_URL, "").orEmpty())
    val couchUrl: StateFlow<String> = _couchUrl
    private val _couchUser = MutableStateFlow(prefs.getString(KEY_COUCH_USER, "").orEmpty())
    val couchUser: StateFlow<String> = _couchUser
    private val _couchPassword = MutableStateFlow(decryptSecret(prefs.getString(KEY_COUCH_PASSWORD, null)))
    val couchPassword: StateFlow<String> = _couchPassword
    private val _dbPrefix = MutableStateFlow(prefs.getString(KEY_DB_PREFIX, "").orEmpty())
    val dbPrefix: StateFlow<String> = _dbPrefix

    /** Local diagnostics: app events and crash records appended to a file in
     *  the app's own storage; nothing leaves the device. Off by default. */
    private val _diagnosticsEnabled = MutableStateFlow(prefs.getBoolean(KEY_DIAGNOSTICS, false))
    val diagnosticsEnabled: StateFlow<Boolean> = _diagnosticsEnabled

    /** True when the CouchDB connection has everything it needs. Screens gate
     *  on this, so filling the fields in turns the app on without a process
     *  restart. [configured] is a StateFlow recomputed on every setter, so a
     *  screen collecting it flips over the moment the last field is saved
     *  (HealthAppRoot gates on it; a plain function read never recomposes). */
    private fun computeConfigured(): Boolean =
        _couchUrl.value.isNotBlank() && _couchUser.value.isNotBlank() &&
            _couchPassword.value.isNotBlank() && _dbPrefix.value.isNotBlank()

    private val _configured = MutableStateFlow(computeConfigured())

    private fun recompute() {
        _configured.value = computeConfigured()
    }

    val configured: StateFlow<Boolean> = _configured

    fun couchConfigured(): Boolean = _configured.value

    fun setCouchUrl(url: String) {
        _couchUrl.value = url.trim().trimEnd('/')
        prefs.edit { putString(KEY_COUCH_URL, _couchUrl.value) }
        recompute()
    }

    fun setCouchUser(user: String) {
        _couchUser.value = user.trim()
        prefs.edit { putString(KEY_COUCH_USER, _couchUser.value) }
        recompute()
    }

    fun setCouchPassword(password: String) {
        _couchPassword.value = password
        prefs.edit { putString(KEY_COUCH_PASSWORD, cipher.encrypt(password)) }
        recompute()
    }

    fun setDbPrefix(prefix: String) {
        _dbPrefix.value = prefix.trim()
        prefs.edit { putString(KEY_DB_PREFIX, _dbPrefix.value) }
        recompute()
    }

    fun setDiagnosticsEnabled(enabled: Boolean) {
        _diagnosticsEnabled.value = enabled
        prefs.edit { putBoolean(KEY_DIAGNOSTICS, enabled) }
    }

    private fun decryptSecret(encoded: String?): String =
        encoded?.takeIf { it.isNotBlank() }?.let { runCatching { cipher.decrypt(it) }.getOrDefault("") } ?: ""

    companion object {
        private const val KEY_COUCH_URL = "couch_url"
        private const val KEY_COUCH_USER = "couch_user"
        private const val KEY_COUCH_PASSWORD = "couch_password"
        private const val KEY_DB_PREFIX = "db_prefix"
        private const val KEY_DIAGNOSTICS = "diagnostics_enabled"
    }
}
