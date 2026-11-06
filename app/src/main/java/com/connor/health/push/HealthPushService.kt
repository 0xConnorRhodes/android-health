package com.connor.health.push

import com.connor.health.HealthApp
import com.connor.health.data.Telemetry
import com.connor.health.notifications.ChatNotifier
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

class HealthPushService : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        PushRegistrar.onNewEndpoint(this, endpoint.url)
    }

    override fun onMessage(message: PushMessage, instance: String) {
        val json = runCatching { JSONObject(String(message.content)) }.getOrNull()
        val agent = json?.optString("agent").orEmpty()
        if (agent.isNotBlank() && agent != "food-log") return
        val title = json?.optString("title").orEmpty()
        val preview = json?.optString("preview").orEmpty()
        Telemetry.event("push_message", mapOf("agent" to agent.ifBlank { "food-log" }))
        val api = (applicationContext as? HealthApp)?.agent
        runBlocking {
            val text = runCatching {
                api?.activeThread()?.messages?.lastOrNull { it.role == "assistant" }?.text
            }.getOrNull()?.takeIf { !it.isNullOrBlank() } ?: preview
            if (text.isNotBlank()) {
                ChatNotifier.notifyIfUnwatched(
                    this@HealthPushService,
                    title.ifBlank { "food-log" },
                    text,
                )
            }
        }
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        Telemetry.event("push_register_fail", mapOf("reason" to reason.name))
    }

    override fun onUnregistered(instance: String) {
        PushRegistrar.onUnregistered(this)
    }
}
