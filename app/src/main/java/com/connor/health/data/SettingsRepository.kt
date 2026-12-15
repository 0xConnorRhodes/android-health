package com.connor.health.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant

/**
 * App-wide settings stored in CouchDB so they can be shared with other
 * clients (the web client and other devices). All values live in a single document:
 *
 *   db:  `app-settings`
 *   id:  `targets`
 *   { "target_calories": <int>,
 *     "target_protein_g": <number>,   // optional — absent means "not set"
 *     "target_fat_g": <number>,       // optional
 *     "target_carbs_g": <number>,     // optional
 *     "updated_at": <iso-8601> }
 *
 * Exposes a [StateFlow] so the UI recomputes instantly when a value changes.
 * Falls back to [DEFAULT_TARGET_CALORIES] (and no macro targets) until the
 * doc loads / if it is absent.
 */
class SettingsRepository(
    private val deps: HealthDeps,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    /** Per-call accessors: the connection and the database name follow the
     *  on-device settings, so a Settings change applies without a restart. */
    private val couch get() = deps.couch()
    private val DB get() = deps.db(DB_SUFFIX)

    private val _targets = MutableStateFlow(Targets(DEFAULT_TARGET_CALORIES))
    val targetsFlow: StateFlow<Targets> = _targets.asStateFlow()

    /** Cached `_rev` of the settings doc; null until loaded / after first create. */
    private var rev: String? = null

    init { load() }

    /** Fetch the settings doc (creating the db if needed) and update the flow. */
    fun load() {
        scope.launch {
            runCatching {
                couch.ensureDb(DB)
                val doc = couch.get(DB, DOC_ID)
                if (doc != null) {
                    rev = doc.optString("_rev").takeIf { it.isNotBlank() }
                    _targets.value = doc.toTargets()
                } else {
                    rev = null
                }
            }
        }
    }

    /**
     * Persist [targets]. Creates the doc on first write; a macro target of
     * null removes that key from the doc (not set). Unknown fields already on
     * the doc are preserved. On a 409 rev race, re-GETs and retries once
     * before giving up.
     */
    fun setTargets(targets: Targets) {
        scope.launch {
            runCatching { write(targets) }.onFailure { e ->
                if (e is RevConflict) {
                    couch.get(DB, DOC_ID)?.let { rev = it.optString("_rev").takeIf { it.isNotBlank() } }
                    runCatching { write(targets) }
                }
            }
        }
    }

    private suspend fun write(targets: Targets) {
        val existing = couch.get(DB, DOC_ID)
        val body = if (existing != null) JSONObject(existing.toString()) else JSONObject()
        body.put("target_calories", targets.calories)
        body.putMacro("target_protein_g", targets.proteinG)
        body.putMacro("target_fat_g", targets.fatG)
        body.putMacro("target_carbs_g", targets.carbsG)
        body.put("updated_at", Instant.now().toString())
        val latestRev = existing?.optString("_rev")?.takeIf { it.isNotBlank() } ?: rev
        if (latestRev != null) body.put("_rev", latestRev) else body.remove("_rev")
        rev = couch.put(DB, DOC_ID, body)
        _targets.value = targets
    }

    companion object {
        const val DEFAULT_TARGET_CALORIES = 1600
        const val DB_SUFFIX = "app-settings"
        private const val DOC_ID = "targets"
    }
}

/** Store [value] under [key] as a JSON number, or remove the key when null. */
private fun JSONObject.putMacro(key: String, value: Double?) {
    if (value == null) {
        remove(key)
    } else if (value == value.toInt().toDouble()) {
        put(key, value.toInt())
    } else {
        put(key, value)
    }
}

/** Parse the settings doc into [Targets]; absent macro keys mean "not set". */
fun JSONObject.toTargets(): Targets = Targets(
    calories = optInt("target_calories", SettingsRepository.DEFAULT_TARGET_CALORIES),
    proteinG = if (has("target_protein_g")) optDouble("target_protein_g") else null,
    fatG = if (has("target_fat_g")) optDouble("target_fat_g") else null,
    carbsG = if (has("target_carbs_g")) optDouble("target_carbs_g") else null,
)
