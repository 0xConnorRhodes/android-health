package com.connor.health.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Debug-only e2e hook: writes the CouchDB connection settings from
 *  broadcast extras, so a scenario can configure the app against the local
 *  database double the same way the Settings UI would, without driving the
 *  form. Mirrors the SettingsStore setters exactly (the same keys, the same
 *  Keystore encryption at rest). Not present in any release variant: the
 *  receiver lives in src/debug. */
class SettingsTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val store = SettingsStore(context)
        intent.getStringExtra("base_url")?.let { store.setCouchUrl(it) }
        intent.getStringExtra("db_prefix")?.let { store.setDbPrefix(it) }
        intent.getStringExtra("user")?.let { store.setCouchUser(it) }
        intent.getStringExtra("password")?.let { store.setCouchPassword(it) }
    }

    companion object { const val ACTION = "com.connor.health.SETTINGS_TEST" }
}
