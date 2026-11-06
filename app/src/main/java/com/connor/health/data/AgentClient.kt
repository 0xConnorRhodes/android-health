package com.connor.health.data

import android.util.Log
import com.connor.health.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

/** A rendered chat message in the assistant thread. */
data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String,        // "user" | "assistant" | "system"
    val text: String,
)

/** The active thread of the assistant (GET /messages or after a send). */
data class ActiveThread(
    val threadId: String? = null,
    val title: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val generating: Boolean = false,
    val runId: String? = null,
    val running: Boolean = false,
)

/** A saved conversation under the agent (one session). */
data class ThreadSummary(
    val id: String,
    val title: String,
    val preview: String,
    val active: Boolean,
    val lastActivity: Long,
    val messageCount: Int,
)

/**
 * Talks to the messaging backend (agents.example.com) to chat with the
 * assistant. Generation is server-owned: [send] starts a run and returns
 * immediately; callers poll [activeThread] until `generating` flips false.
 *
 * Adapted from the sibling messenger app (ApiClient.kt), scoped to a single
 * fixed agent (BuildConfig.AGENT_NAME).
 */
class AgentClient(
    private val baseUrl: String = BuildConfig.AGENT_URL,
    private val apiKey: String = BuildConfig.AGENT_API_KEY,
    private val agent: String = BuildConfig.AGENT_NAME,
) {
    private val json = "application/json; charset=utf-8".toMediaType()

    private companion object {
        /** logcat tag for HTTP/send diagnostics (`adb logcat -s HealthAgent`). */
        private const val TAG = "HealthAgent"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Active thread + message history (works while the session is spun down). */
    suspend fun activeThread(): ActiveThread = withContext(Dispatchers.IO) {
        val req = req("/agents/${enc(agent)}/messages").get().build()
        client.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "messages: ${resp.code}" }
            parseActive(JSONObject(resp.body!!.string()))
        }
    }

    /** Accept a message and start a server-owned generation. Returns immediately.
     *
     * [attachments] are ids previously returned by [attach]; the server inlines
     * images into the pi prompt and references other files by disk path. */
    suspend fun send(
        threadId: String?,
        message: String,
        attachments: List<String> = emptyList(),
    ): ActiveThread = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("message", message)
            if (attachments.isNotEmpty()) put("attachments", JSONArray(attachments))
        }.toString().toRequestBody(json)
        val path = if (threadId != null)
            "/agents/${enc(agent)}/threads/${enc(threadId)}/send"
        else
            "/agents/${enc(agent)}/send"
        client.newCall(req(path).post(body).build()).execute().use { resp ->
            if (resp.code == 409) error("busy")
            if (!resp.isSuccessful) {
                Log.e(TAG, "send path=%s attachments=%d -> HTTP %d".format(path, attachments.size, resp.code))
            }
            check(resp.isSuccessful) { "send: ${resp.code}" }
            val o = JSONObject(resp.body!!.string())
            ActiveThread(
                threadId = o.optString("threadId").takeIf { it.isNotBlank() && it != "null" },
                title = o.optString("title"),
                messages = parseMessages(o.optJSONArray("messages")),
                generating = true,
                runId = o.optString("runId").takeIf { it.isNotBlank() && it != "null" },
            )
        }
    }

    suspend fun listThreads(): List<ThreadSummary> = withContext(Dispatchers.IO) {
        client.newCall(req("/agents/${enc(agent)}/threads").get().build()).execute().use { resp ->
            check(resp.isSuccessful) { "threads: ${resp.code}" }
            val arr = JSONObject(resp.body!!.string()).optJSONArray("threads") ?: JSONArray()
            (0 until arr.length()).map { parseSummary(arr.getJSONObject(it)) }
        }
    }

    /** Create a fresh active conversation (files the current thread). */
    suspend fun createThread(title: String = ""): ActiveThread = withContext(Dispatchers.IO) {
        val body = JSONObject().put("title", title).toString().toRequestBody(json)
        client.newCall(req("/agents/${enc(agent)}/threads").post(body).build()).execute().use { resp ->
            check(resp.isSuccessful) { "new thread: ${resp.code}" }
            parseActive(JSONObject(resp.body!!.string()))
        }
    }

    /** Resume a previous session: makes it active, returns its history. */
    suspend fun activateThread(threadId: String): ActiveThread = withContext(Dispatchers.IO) {
        client.newCall(req("/agents/${enc(agent)}/threads/${enc(threadId)}/activate").post("{}".toRequestBody(json)).build())
            .execute().use { resp ->
                check(resp.isSuccessful) { "activate: ${resp.code}" }
                parseActive(JSONObject(resp.body!!.string()))
            }
    }

    suspend fun deleteThread(threadId: String) = withContext(Dispatchers.IO) {
        client.newCall(req("/agents/${enc(agent)}/threads/${enc(threadId)}").delete().build()).execute().use { resp ->
            check(resp.isSuccessful) { "delete thread: ${resp.code}" }
        }
        Unit
    }

    suspend fun stop() = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(req("/agents/${enc(agent)}/stop").post("{}".toRequestBody(json)).build()).execute().close()
        }
    }

    suspend fun abort() = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(req("/agents/${enc(agent)}/abort").post("{}".toRequestBody(json)).build()).execute().close()
        }
    }

    /** Heartbeat: Chat tab is visible (suppresses Pushover while fresh). */
    suspend fun touchPresence(threadId: String) = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(
                req("/agents/${enc(agent)}/threads/${enc(threadId)}/presence")
                    .post("{}".toRequestBody(json))
                    .build(),
            ).execute().close()
        }
    }

    suspend fun registerPush(app: String, deviceId: String, endpoint: String) =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("app", app)
                .put("deviceId", deviceId)
                .put("endpoint", endpoint)
            client.newCall(req("/push/register").post(body.toString().toRequestBody(json)).build())
                .execute()
                .use { resp ->
                    check(resp.isSuccessful) { "push register: ${resp.code}" }
                }
        }

    suspend fun unregisterPush(deviceId: String) = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(req("/push/register/${enc(deviceId)}").delete().build())
                .execute()
                .close()
        }
    }

    /** Upload parts; returns the server attachment refs (id + kind). */
    suspend fun attach(parts: List<UploadPart>): List<AttachmentRef> =
        withContext(Dispatchers.IO) {
            val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
            for (p in parts) {
                builder.addFormDataPart(
                    "files",
                    p.name,
                    p.bytes.toRequestBody(p.mimeType.toMediaTypeOrNull()),
                )
            }
            client.newCall(req("/agents/${enc(agent)}/attach").post(builder.build()).build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.e(TAG, "attach parts=%d -> HTTP %d".format(parts.size, resp.code))
                }
                check(resp.isSuccessful) { "attach: ${resp.code}" }
                val arr = JSONObject(resp.body!!.string()).getJSONArray("attachments")
                (0 until arr.length()).map {
                    val o = arr.getJSONObject(it)
                    AttachmentRef(
                        id = o.getString("id"),
                        kind = o.optString("kind"),
                        filename = o.optString("filename"),
                    )
                }
            }
        }

    // -- parsing -----------------------------------------------------------

    private fun parseActive(o: JSONObject) = ActiveThread(
        threadId = o.optString("threadId").takeIf { it.isNotBlank() && it != "null" },
        title = o.optString("title"),
        messages = parseMessages(o.optJSONArray("messages")),
        generating = o.optBoolean("generating"),
        runId = o.optString("runId").takeIf { it.isNotBlank() && it != "null" },
        running = o.optBoolean("running"),
    )

    private fun parseSummary(o: JSONObject) = ThreadSummary(
        id = o.getString("id"),
        title = o.optString("title"),
        preview = o.optString("preview"),
        active = o.optBoolean("active"),
        lastActivity = o.optLong("lastActivity"),
        messageCount = o.optInt("messageCount"),
    )

    private fun parseMessages(arr: JSONArray?): List<ChatMessage> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ChatMessage(role = o.optString("role"), text = o.optString("text"))
        }
    }

    private fun req(path: String): Request.Builder =
        Request.Builder().url("$baseUrl$path").header("X-API-Key", apiKey)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
