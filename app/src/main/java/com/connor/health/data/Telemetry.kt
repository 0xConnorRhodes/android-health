package com.connor.health.data

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local diagnostics: app events and crash records appended to a file in
 * the app's own storage. Nothing ever leaves the device, there is no
 * network client here at all. Recording is off by default (Settings >
 * Diagnostics); the flag is re-read for every event, so turning it on
 * takes effect without a restart.
 *
 * Performance contract: diagnostics must never cost frame time.
 *  - [event] only snapshots a small map onto a concurrent queue and returns.
 *    No JSON, no locks on the caller.
 *  - A dedicated `telemetry` thread coalesces ~75 ms of events and appends
 *    them as one file write, so bursts are one write, not N.
 *
 * File shape: files/telemetry/events.jsonl, one JSON doc per line
 * (type, device, session, ts, source_hash, payload). Crash snapshots
 * persist to last_crash.json first, so a crash killed before the next
 * flush still lands in the file on the next launch.
 */
object Telemetry {
    private const val TAG = "Telemetry"
    private const val EVENTS_FILE = "telemetry/events.jsonl"
    private const val CRASH_FILE = "last_crash.json"
    private const val COALESCE_MS = 75L
    private const val MAX_BATCH = 64

    private val dispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "telemetry").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val rng = SecureRandom()
    private val queue = ConcurrentLinkedQueue<PendingEvent>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val workerStarted = AtomicBoolean(false)

    private var enabled: () -> Boolean = { false }
    private var device: String = "unknown"
    private var sourceHash: String = com.connor.health.BuildConfig.SOURCE_HASH
    private var session: String = newId()
    private var filesDir: File? = null

    fun init(context: Context, diagnosticsEnabled: () -> Boolean = { false }) {
        filesDir = context.filesDir
        enabled = diagnosticsEnabled
        device = "${Build.MANUFACTURER}-${Build.MODEL}"
        startWorker()
    }

    fun event(type: String, payload: Map<String, Any?> = emptyMap()) {
        if (!enabled()) return
        queue.add(
            PendingEvent(
                type = type,
                payload = if (payload.isEmpty()) emptyMap() else HashMap(payload),
                ts = Instant.now().toString(),
            ),
        )
        wake.trySend(Unit)
    }

    fun reportCrash(thread: Thread, throwable: Throwable) {
        // The crash record is gated by the same toggle as the event stream.
        if (!enabled()) return
        val dir = filesDir ?: return
        val payload = JSONObject().apply {
            put("thread", thread.name)
            put("exception", throwable.javaClass.name)
            put("message", throwable.message ?: "")
            put("stack", throwable.stackTraceToString())
        }
        val doc = baseDoc("crash", Instant.now().toString(), payload).apply {
            put("_id", "crash-${System.currentTimeMillis()}-${newId()}")
        }
        runCatching {
            val f = File(dir, CRASH_FILE)
            f.parentFile?.mkdirs()
            f.writeText(doc.toString())
        }
        Log.e(TAG, "crash on ${thread.name}: $throwable")
    }

    /** Append a persisted crash record to the events file (the crash died
     *  before the worker could flush it). Gated by the same toggle. */
    fun flushPendingCrash() {
        if (!enabled()) return
        val dir = filesDir ?: return
        scope.launch {
            val f = File(dir, CRASH_FILE)
            if (!f.exists()) return@launch
            runCatching {
                val text = f.readText().trim()
                if (text.isNotEmpty()) append(text + "\n")
            }
            runCatching { f.delete() }
        }
    }

    private fun startWorker() {
        if (!workerStarted.compareAndSet(false, true)) return
        scope.launch {
            for (signal in wake) {
                delay(COALESCE_MS)
                flushQueue()
            }
        }
    }

    private fun flushQueue() {
        val dir = filesDir ?: return
        while (true) {
            val batch = ArrayList<PendingEvent>(MAX_BATCH)
            while (batch.size < MAX_BATCH) {
                val next = queue.poll() ?: break
                batch.add(next)
            }
            if (batch.isEmpty()) return
            val lines = StringBuilder()
            for (e in batch) {
                lines.append(docFrom(e).toString()).append('\n')
            }
            runCatching { append(lines.toString()) }
        }
    }

    /** One locked append; the worker thread is the only writer. */
    private fun append(text: String) {
        val f = File(filesDir, EVENTS_FILE)
        f.parentFile?.mkdirs()
        f.appendText(text)
    }

    private fun docFrom(event: PendingEvent): JSONObject =
        baseDoc(event.type, event.ts, toJson(event.payload).takeIf { event.payload.isNotEmpty() })

    private fun baseDoc(type: String, ts: String, payloadJson: JSONObject?): JSONObject {
        val doc = JSONObject()
        if (payloadJson != null) doc.put("payload", payloadJson)
        doc.put("type", type)
        doc.put("device", device)
        doc.put("session", session)
        doc.put("ts", ts)
        doc.put("source_hash", sourceHash)
        return doc
    }

    private fun toJson(map: Map<String, Any?>): JSONObject {
        val o = JSONObject()
        for ((k, v) in map) {
            when (v) {
                null -> {}
                is Map<*, *> -> @Suppress("UNCHECKED_CAST") o.put(k, toJson(v as Map<String, Any?>))
                is List<*> -> o.put(k, org.json.JSONArray(v))
                is Number, is Boolean, is String -> o.put(k, v)
                else -> o.put(k, v.toString())
            }
        }
        return o
    }

    private fun newId(): String {
        val bytes = ByteArray(8)
        rng.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private data class PendingEvent(
        val type: String,
        val payload: Map<String, Any?>,
        val ts: String,
    )
}
