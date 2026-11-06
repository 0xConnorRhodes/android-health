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
 * App-wide settings stored in CouchDB so they can be shared with other clients
 * (e.g. the food_log web app). All values live in a single document:
 *
 *   db:  `app_settings`
 *   id:  `food-log`
 *   { "target_calories": <int>, "updated_at": <iso-8601> }
 *
 * Other apps read the target via `GET app_settings/food-log` -> `target_calories`.
 *
 * Exposes a [StateFlow] so the UI recomputes instantly when the value changes.
 * Falls back to [DEFAULT_TARGET_CALORIES] until the doc loads / if it is absent.
 */
class SettingsRepository(
    private val couch: Couch,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _targetCalories = MutableStateFlow(DEFAULT_TARGET_CALORIES)
    val targetCaloriesFlow: StateFlow<Int> = _targetCalories.asStateFlow()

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
                    _targetCalories.value = doc.optInt("target_calories", DEFAULT_TARGET_CALORIES)
                } else {
                    rev = null
                }
            }
        }
    }

    /**
     * Persist [value] as `target_calories`. Creates the doc on first write; on a
     * 409 rev race, re-GETs and retries once before giving up.
     */
    fun setTargetCalories(value: Int) {
        scope.launch {
            runCatching { write(value) }.onFailure { e ->
                if (e is RevConflict) {
                    couch.get(DB, DOC_ID)?.let { rev = it.optString("_rev").takeIf { it.isNotBlank() } }
                    runCatching { write(value) }
                }
            }
        }
    }

    private suspend fun write(value: Int) {
        val body = JSONObject()
            .put("target_calories", value)
            .put("updated_at", Instant.now().toString())
        rev?.let { body.put("_rev", it) }
        rev = couch.put(DB, DOC_ID, body)
        _targetCalories.value = value
    }

    companion object {
        const val DEFAULT_TARGET_CALORIES = 1600
        private const val DB = "app_settings"
        private const val DOC_ID = "food-log"
    }
}
