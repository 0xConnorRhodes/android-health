package com.connor.health.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.Instant

/**
 * Reads/writes the daily consumption log in `daily-log`.
 *
 * Day slicing mirrors the web client exactly: an America/Chicago local
 * day is converted to UTC boundaries and the `timestamp` field (an ISO-8601
 * UTC string) is compared lexicographically with `$gte`/`$lt`.
 */
class FoodLogRepository(
    private val deps: HealthDeps,
    /** Zone the daily log is interpreted in. */
    private val zone: ZoneId = ZoneId.of("America/Chicago"),
) {
    /** Per-call accessors: the connection and the database name follow the
     *  on-device settings, so a Settings change applies without a restart. */
    private val couch get() = deps.couch()
    private val DB get() = deps.db(DB_SUFFIX)

    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 16)

    /**
     * Emits whenever the daily log is mutated — either a local write/delete via
     * this repo, or an external one signalled through [notifyChanged] (e.g.
     * an external client logging food). Screens showing log data
     * collect this to refresh without a manual pull.
     */
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    /**
     * Notify collectors that the log may have changed externally (another
     * client wrote to CouchDB). Idempotent; safe to call speculatively.
     */
    fun notifyChanged() {
        _changes.tryEmit(Unit)
    }
    /** Roll up a day's entries into a [DaySummary], using [targets]. */
    fun summaryOf(
        targets: Targets,
        foods: List<LogEntry>,
        medicines: List<LogEntry>,
    ): DaySummary = DaySummary(targets, foods, medicines)

    /** All log entries whose timestamp falls on [date] (local day). */
    suspend fun getDay(date: LocalDate): List<LogEntry> {
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        // Stored timestamps are ISO-8601 *UTC* with a trailing Z, so the
        // lexicographic $gte/$lt boundaries must be UTC strings too. Formatting
        // the instants in `zone` instead of UTC silently shifts the window by
        // the zone offset and hides entries logged in the evening from "today".
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC)
        val lo = fmt.format(start)
        val hi = fmt.format(end)
        val selector = JSONObject().put(
            "timestamp",
            JSONObject().put("\$gte", lo).put("\$lt", hi),
        )
        val entries = couch.find(DB, selector)
            .map { it.toLogEntry() }
            .sortedBy { it.timestamp }
        Telemetry.event(
            "load_day",
            mapOf(
                "date" to date.toString(),
                "zone" to zone.id,
                "gte" to lo,
                "lt" to hi,
                "matched" to entries.size,
            ),
        )
        return entries
    }

    /**
     * Log [food] eaten now in [amount] servings. Per-serving [LibraryFood.nutrition]
     * is scaled by [amount] (the daily total sums nutrition directly, so the
     * stored value must be the total for the entry). Returns the new entry.
     */
    suspend fun log(food: LibraryFood, amount: Double, unit: String, when_: Instant = Instant.now()): LogEntry {
        val scaled = food.nutrition.mapValues { (_, v) -> v * amount }
        val doc = JSONObject().apply {
            put("name", food.name)
            put("type", food.type)
            put("amount", amount)
            put("unit", unit)
            put("timestamp", isoNow(when_))
            put("nutrition", JSONObject(scaled))
        }
        val (id, rev) = couch.insert(DB, doc)
        _changes.tryEmit(Unit)
        return LogEntry(id, rev, food.name, food.type, amount, unit, isoNow(when_), scaled)
    }

    /**
     * Overwrite [entry] in `daily-log` only. Never touches
     * `food-catalog` — a manual override is per-log, not a catalog edit.
     * Unknown fields on the existing doc (and extra nutrient keys the editor
     * doesn't show) are preserved. Retries once or twice on a 409 rev race.
     */
    suspend fun update(entry: LogEntry): LogEntry {
        var attempt = 0
        while (true) {
            try {
                return updateOnce(entry)
            } catch (e: RevConflict) {
                attempt++
                if (attempt >= 3) throw e
            }
        }
    }

    private suspend fun updateOnce(entry: LogEntry): LogEntry {
        val existing = couch.get(DB, entry.id)
            ?: error("log entry ${entry.id} is gone")
        val doc = JSONObject(existing.toString()).apply {
            put("name", entry.name)
            put("type", entry.type)
            put("amount", entry.amount)
            put("unit", entry.unit)
            put("timestamp", entry.timestamp)
            put("nutrition", mergeNutrition(optJSONObject("nutrition"), entry.nutrition))
            put("_id", entry.id)
            put("_rev", optString("_rev").ifBlank { entry.rev })
        }
        val rev = couch.put(DB, entry.id, doc)
        _changes.tryEmit(Unit)
        Telemetry.event(
            "update_food",
            mapOf("id" to entry.id, "name" to entry.name, "amount" to entry.amount),
        )
        return entry.copy(rev = rev)
    }

    suspend fun delete(entry: LogEntry): Boolean {
        val ok = couch.delete(DB, entry.id, entry.rev)
        Telemetry.event("delete_food", mapOf("id" to entry.id, "name" to entry.name, "ok" to ok))
        if (ok) _changes.tryEmit(Unit)
        return ok
    }

    companion object {
        const val DB_SUFFIX = "food-log"

        /** ISO-8601 UTC with milliseconds and a trailing Z, e.g. 2026-05-23T13:18:47.354Z. */
        fun isoNow(instant: Instant = Instant.now()): String =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
                .withZone(ZoneOffset.UTC).format(instant)

        /**
         * Overlay [edited] onto the stored nutrition object, keeping extra keys
         * the UI doesn't edit (e.g. saturated_fat_g). Editable keys absent from
         * [edited] are dropped (the user cleared them).
         */
        internal fun mergeNutrition(existing: JSONObject?, edited: Map<String, Double>): JSONObject {
            val out = JSONObject()
            if (existing != null) {
                val keys = existing.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k !in LibraryFood.EDITABLE_NUTRIENTS) out.put(k, existing.get(k))
                }
            }
            for ((k, v) in edited) out.put(k, v)
            return out
        }
    }
}

/** Parse a daily-log doc into a [LogEntry]. */
fun JSONObject.toLogEntry(): LogEntry = LogEntry(
    id = optString("_id"),
    rev = optString("_rev"),
    name = optString("name"),
    type = optString("type", "food"),
    amount = optDouble("amount", 1.0),
    unit = optString("unit"),
    timestamp = optString("timestamp"),
    nutrition = objToMap(optJSONObject("nutrition")),
)
