package com.connor.health.push

import android.app.Activity
import android.content.Context
import android.util.Log
import com.connor.health.HealthApp
import com.connor.health.data.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.UnifiedPush
import java.util.UUID

object PushRegistrar {
    private const val PREFS = "unified_push"
    private const val KEY_DEVICE = "device_id"
    private const val APP = "health"
    private const val TAG = "Health"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_DEVICE, null)
        if (!existing.isNullOrBlank()) return existing
        val id = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE, id).apply()
        return id
    }

    fun register(activity: Activity) {
        val distributors = UnifiedPush.getDistributors(activity)
        Telemetry.event("push_register_attempt", mapOf("distributors" to distributors.size))
        if (distributors.isEmpty()) {
            Log.w(TAG, "no UnifiedPush distributor installed")
            Telemetry.event("push_no_distributor")
            return
        }
        UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { success ->
            if (!success) return@tryUseCurrentOrDefaultDistributor
            UnifiedPush.register(activity, messageForDistributor = "Health")
        }
    }

    fun onNewEndpoint(context: Context, endpoint: String) {
        val id = deviceId(context)
        val api = (context.applicationContext as? HealthApp)?.agent ?: return
        scope.launch {
            runCatching { api.registerPush(APP, id, endpoint) }
                .onSuccess { Telemetry.event("push_endpoint", mapOf("ok" to true)) }
                .onFailure { e ->
                    Log.w(TAG, "push register failed: %s".format(e.message))
                    Telemetry.event("push_endpoint", mapOf("ok" to false, "error" to e.message))
                }
        }
    }

    fun onUnregistered(context: Context) {
        val id = deviceId(context)
        val api = (context.applicationContext as? HealthApp)?.agent
        scope.launch {
            runCatching { api?.unregisterPush(id) }
            Telemetry.event("push_unregistered")
        }
    }
}
