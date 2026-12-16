package com.connor.health.data

import org.json.JSONObject

/**
 * Reads/writes health metric readings in `metrics-db` — one doc per
 * reading: `{type, timestamp, ...values}`. Values are atomic numbers:
 * single-quantity types store `amount` + `unit` (weight in pounds, waist/hips in
 * inches, temperature in Fahrenheit); blood_pressure stores integer
 * `systolic`/`diastolic` (mmHg implied). An optional `note` may ride along.
 */
class MetricsRepository(private val deps: HealthDeps) {
    /** Per-call accessors: the connection and the database name follow the
     *  on-device settings, so a Settings change applies without a restart. */
    private val couch get() = deps.couch()
    private val DB get() = deps.db(DB_SUFFIX)

    /** All readings, newest first. */
    suspend fun getAll(): List<MetricReading> =
        couch.allDocs(DB).map { it.toMetricReading() }
            .sortedByDescending { it.timestamp }

    /** The most recent reading of each type present. */
    suspend fun latestByType(): List<MetricReading> =
        getAll().groupBy { it.type }.values.mapNotNull { it.maxByOrNull { r -> r.timestamp } }

    /** All readings of one [type], newest first. */
    suspend fun history(type: String): List<MetricReading> =
        getAll().filter { it.type == type }

    /** Insert [reading] as a new doc; CouchDB mints the _id. */
    suspend fun add(reading: MetricReading): MetricReading {
        val (id, rev) = couch.insert(DB, reading.toJson())
        return reading.copy(id = id, rev = rev)
    }

    /**
     * Overwrite [reading]. Unknown fields on the existing doc are preserved.
     * Retries on a 409 rev race, like [FoodLogRepository.update].
     */
    suspend fun update(reading: MetricReading): MetricReading {
        var attempt = 0
        while (true) {
            try {
                return updateOnce(reading)
            } catch (e: RevConflict) {
                attempt++
                if (attempt >= 3) throw e
            }
        }
    }

    private suspend fun updateOnce(reading: MetricReading): MetricReading {
        val existing = couch.get(DB, reading.id)
            ?: error("metric reading ${reading.id} is gone")
        val doc = JSONObject(existing.toString())
        // Start from the stored doc (preserving unknown fields), then overlay
        // the editable shape. Value keys not used by this type are removed so
        // switching a reading's type never leaves stale values behind.
        doc.put("type", reading.type)
        doc.put("timestamp", reading.timestamp)
        doc.putValueKeys(reading)
        if (reading.note.isBlank()) doc.remove("note") else doc.put("note", reading.note)
        doc.put("_id", reading.id)
        doc.put("_rev", existing.optString("_rev").ifBlank { reading.rev })
        val rev = couch.put(DB, reading.id, doc)
        return reading.copy(rev = rev)
    }

    suspend fun delete(reading: MetricReading): Boolean =
        couch.delete(DB, reading.id, reading.rev)

    companion object {
        const val DB_SUFFIX = "metrics"
    }
}

/** Write the type's value keys onto [this], removing the ones it doesn't use. */
private fun JSONObject.putValueKeys(reading: MetricReading) {
    if (reading.type == "blood_pressure") {
        remove("amount")
        remove("unit")
        reading.systolic?.let { put("systolic", it) } ?: remove("systolic")
        reading.diastolic?.let { put("diastolic", it) } ?: remove("diastolic")
    } else {
        remove("systolic")
        remove("diastolic")
        reading.amount?.let { put("amount", it) } ?: remove("amount")
        reading.unit?.let { put("unit", it) } ?: remove("unit")
    }
}

/** Build the CouchDB JSON body for a [MetricReading] (no _id/_rev). */
fun MetricReading.toJson(): JSONObject = JSONObject().apply {
    put("type", type)
    put("timestamp", timestamp)
    putValueKeys(this@toJson)
    if (note.isNotBlank()) put("note", note)
}

/** Parse a metrics-db doc into a [MetricReading]. */
fun JSONObject.toMetricReading(): MetricReading = MetricReading(
    id = optString("_id"),
    rev = optString("_rev"),
    type = optString("type"),
    timestamp = optString("timestamp"),
    amount = if (has("amount")) optDouble("amount") else null,
    unit = optString("unit").takeIf { it.isNotBlank() },
    systolic = if (has("systolic")) optInt("systolic") else null,
    diastolic = if (has("diastolic")) optInt("diastolic") else null,
    note = optString("note"),
)
