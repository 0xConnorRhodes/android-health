package com.connor.health.ui.chat

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connor.health.HealthApp
import com.connor.health.data.ActiveThread
import com.connor.health.data.AgentClient
import com.connor.health.data.ChatMessage
import com.connor.health.data.StagedAttachment
import com.connor.health.data.UploadPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** A follow-up the user sent while a generation was already running.
 *  Held locally until the current run finishes, then sent in order. */
data class QueuedSend(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val attachmentIds: List<String>,
)

data class ChatUiState(
    val threadId: String? = null,
    val title: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val attachments: List<StagedAttachment> = emptyList(),
    /** User messages accepted during a run, waiting to be sent in order. */
    val outbox: List<QueuedSend> = emptyList(),
    val generating: Boolean = false,
    val loading: Boolean = true,
    val error: String? = null,
) {
    /** A run is active OR follow-ups are lined up behind it. */
    val busy get() = generating || outbox.isNotEmpty()
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val api: AgentClient = HealthApp.get(app).agent
    private val foodLog = HealthApp.get(app).foodLog

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var pollJob: Job? = null
    private var presenceJob: Job? = null

    init { open() }

    /** Heartbeat presence while Chat is the visible tab so Pushover stays quiet. */
    fun setChatVisible(visible: Boolean) {
        presenceJob?.cancel()
        if (!visible) return
        presenceJob = viewModelScope.launch {
            while (isActive) {
                val tid = _state.value.threadId
                if (!tid.isNullOrBlank()) runCatching { api.touchPresence(tid) }
                delay(2_000)
            }
        }
    }

    fun open() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val t = api.activeThread()
                _state.update {
                    it.copy(
                        loading = false,
                        threadId = t.threadId,
                        title = t.title,
                        messages = t.messages,
                        generating = t.generating,
                    )
                }
                val runId = t.runId
                if (t.generating && !runId.isNullOrBlank()) startPoll(runId)
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "load failed") }
            }
        }
    }

    /** Accept a message. If a run is in progress (or one is queued), the
     *  message is staged in [ChatUiState.outbox] and sent automatically once
     *  the current generation finishes — so the user can fire off follow-ups
     *  without waiting. Attachments are read/uploaded now so their content
     *  URIs can't go stale while sitting in the queue. */
    fun send(text: String) {
        val pending = _state.value.attachments
        if (text.isBlank() && pending.isEmpty()) return
        if (pending.isEmpty()) {
            accept(text, emptyList())
            return
        }
        viewModelScope.launch {
            // Read bytes from the staged URIs, upload them, then dispatch the
            // message with the returned attachment ids. Failed reads/uploads
            // are dropped (logged) so one bad file can't block a send.
            val parts = pending.map { Uri.parse(it.uri) }.mapNotNull { readUploadPart(it) }
            _state.update { it.copy(attachments = emptyList()) }
            val ids = if (parts.isNotEmpty()) {
                runCatching { api.attach(parts) }
                    .onFailure { Log.e(TAG, "attach failed parts=%d: %s".format(parts.size, it.message), it) }
                    .getOrDefault(emptyList())
                    .map { it.id }
            } else emptyList()
            Log.i(TAG, "send textLen=%d attachmentIds=%s".format(text.length, ids))
            accept(text, ids)
        }
    }

    /** Either start the send now or queue it behind the active run. */
    private fun accept(text: String, attachmentIds: List<String>) {
        if (!_state.value.busy) {
            launchSend(text, attachmentIds)
        } else {
            val q = QueuedSend(text = text, attachmentIds = attachmentIds)
            _state.update { it.copy(outbox = it.outbox + q, error = null) }
            Log.i(TAG, "queued follow-up textLen=%d pending=%d".format(text.length, _state.value.outbox.size))
        }
    }

    /** Drop a not-yet-sent follow-up from the queue. */
    fun cancelQueued(id: String) {
        _state.update { it.copy(outbox = it.outbox.filterNot { q -> q.id == id }) }
    }

    /** Send the next queued follow-up, if any and nothing is running. Called
     *  after each generation completes (and after [open] reattaches). */
    private fun drainOutbox() {
        if (_state.value.generating) return
        val next = _state.value.outbox.firstOrNull() ?: return
        _state.update { it.copy(outbox = it.outbox.drop(1)) }
        launchSend(next.text, next.attachmentIds)
    }

    /** Optimistic user bubble + accept the server-owned run, then poll. */
    private fun launchSend(text: String, attachmentIds: List<String>) {
        val userMsg = ChatMessage(role = "user", text = text)
        _state.update { it.copy(messages = it.messages + userMsg, generating = true, error = null) }
        val tid = _state.value.threadId
        viewModelScope.launch {
            try {
                val t = api.send(tid, text, attachmentIds)
                _state.update {
                    it.copy(
                        threadId = t.threadId ?: it.threadId,
                        title = t.title.ifBlank { it.title },
                        messages = t.messages.ifEmpty { it.messages },
                    )
                }
                val runId = t.runId
                if (runId != null) startPoll(runId)
                else {
                    _state.update { it.copy(generating = false) }
                    drainOutbox()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e.message == "busy") {
                    // Re-attach to whatever run the server reports.
                    val t = runCatching { api.activeThread() }.getOrNull()
                    val runId = t?.runId
                    _state.update { it.copy(threadId = t?.threadId ?: it.threadId, generating = true) }
                    if (runId != null) startPoll(runId) else open()
                } else {
                    // Hard failure: drop any queued follow-ups too so they
                    // don't sit forever behind a dead run.
                    _state.update { it.copy(generating = false, outbox = emptyList(), error = e.message ?: "send failed") }
                }
            }
        }
    }

    // -- attachments -------------------------------------------------------

    /** Stage picked file/image URIs for the next send. */
    fun addAttachments(uris: Collection<Uri>) {
        val resolver = getApplication<Application>().contentResolver
        val staged = uris.mapNotNull { uri ->
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val name = displayName(uri) ?: "attachment"
            StagedAttachment(uri.toString(), name, mime, mime.startsWith("image/"))
        }
        if (staged.isEmpty()) return
        _state.update { it.copy(attachments = it.attachments + staged) }
    }

    fun removeAttachment(uri: String) {
        _state.update { it.copy(attachments = it.attachments.filterNot { a -> a.uri == uri }) }
    }

    private fun displayName(uri: Uri): String? {
        val resolver = getApplication<Application>().contentResolver
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    private suspend fun readUploadPart(uri: Uri): UploadPart? = withContext(Dispatchers.IO) {
        try {
            val resolver = getApplication<Application>().contentResolver
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val name = displayName(uri) ?: "file"
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: run {
                Log.w(TAG, "readUploadPart: null stream for uri=%s".format(uri))
                return@withContext null
            }
            if (bytes.size.toLong() > MAX_ATTACHMENT_BYTES) {
                Log.w(TAG, "readUploadPart: skip uri=%s mime=%s bytes=%d > max=%d".format(uri, mime, bytes.size, MAX_ATTACHMENT_BYTES))
                return@withContext null
            }
            UploadPart(name, mime, bytes)
        } catch (e: Exception) {
            Log.w(TAG, "readUploadPart failed uri=%s: %s".format(uri, e.message), e)
            null
        }
    }

    /** Start a fresh conversation (files the current thread server-side). */
    fun newConversation() {
        pollJob?.cancel()
        _state.update {
            it.copy(
                threadId = null,
                title = "",
                messages = emptyList(),
                attachments = emptyList(),
                outbox = emptyList(),
                generating = false,
                error = null,
            )
        }
        viewModelScope.launch {
            runCatching { api.createThread() }.onSuccess { t ->
                _state.update { it.copy(threadId = t.threadId, messages = emptyList()) }
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        viewModelScope.launch { runCatching { api.abort() } }
        _state.update { it.copy(generating = false, outbox = emptyList()) }
    }

    private fun startPoll(runId: String) {
        _state.update { it.copy(generating = true) }
        pollJob?.cancel()
        pollJob = viewModelScope.launch { poll(runId) }
    }

    private suspend fun poll(runId: String) {
        while (viewModelScope.isActive) {
            delay(POLL_MS)
            val active: ActiveThread = runCatching { api.activeThread() }.getOrNull() ?: continue
            val stillGenerating = active.generating &&
                (active.runId == null || active.runId == runId)
            if (stillGenerating) continue
            _state.update {
                it.copy(
                    messages = active.messages,
                    title = active.title.ifBlank { it.title },
                    threadId = active.threadId ?: it.threadId,
                    generating = false,
                )
            }
            // The agent may have logged food as part of its reply; signal the
            // food log so the Today screen refreshes without a manual pull.
            foodLog.notifyChanged()
            // If the user fired off follow-ups while this was running, send
            // the next one now (it will re-enable `generating`).
            drainOutbox()
            return
        }
    }

    private companion object {
        const val POLL_MS = 2_000L
        const val TAG = "HealthChat"
        const val MAX_ATTACHMENT_BYTES = 20L * 1024 * 1024
    }
}
