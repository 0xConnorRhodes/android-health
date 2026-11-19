package com.connor.health.ui.today

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connor.health.HealthApp
import com.connor.health.data.DaySummary
import com.connor.health.data.LogEntry
import com.connor.health.data.Targets
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

data class TodayUiState(
    val date: LocalDate = LocalDate.now(ChicagoZone),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val summary: DaySummary? = null,
    val error: String? = null,
    val saving: Boolean = false,
)

/** Zone the daily log is interpreted in (America/Chicago, matching the web app). */
val ChicagoZone: ZoneId = ZoneId.of("America/Chicago")

class TodayViewModel(app: Application) : AndroidViewModel(app) {
    private val foodLog = HealthApp.get(app).foodLog
    private val settings = HealthApp.get(app).settings

    private val _state = MutableStateFlow(TodayUiState())
    val state: StateFlow<TodayUiState> = _state.asStateFlow()

    /** One-shot user-facing messages (snackbar), decoupled from [state]. */
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    /** Last loaded entries, kept so a changed calorie target can re-roll the
     *  summary without refetching. */
    private var cachedFoods: List<LogEntry> = emptyList()
    private var cachedMeds: List<LogEntry> = emptyList()
    private var hasLoaded = false
    /** Monotonic generation so a slow earlier [load] can't overwrite state with
     *  stale data when a newer load was already started (e.g. logging two foods
     *  in quick succession fires [foodLog.changes] twice). Only the newest
     *  load's result is applied. */
    private var loadSeq = 0L

    init {
        // Recompute the summary whenever the persisted targets change.
        viewModelScope.launch { settings.targetsFlow.collect { rebuildSummary() } }
        // Auto-refresh when the log changes — a local log/delete (Log page) or
        // an external write (e.g. an external client logging food).
        viewModelScope.launch { foodLog.changes.collect { load() } }
        // Fresh data on every launch: [load] keeps the current summary while
        // refetching, so a warm relaunch just swaps in what changed.
        viewModelScope.launch {
            HealthApp.get(app).foregrounded.collect { load() }
        }
        load(initial = true)
    }

    private fun rebuildSummary() {
        if (!hasLoaded) return
        val targets = settings.targetsFlow.value
        _state.update { it.copy(summary = foodLog.summaryOf(targets, cachedFoods, cachedMeds)) }
    }

    fun load(initial: Boolean = false) {
        val date = _state.value.date
        val gen = ++loadSeq
        _state.update { it.copy(loading = initial && it.summary == null, refreshing = !initial, error = null) }
        viewModelScope.launch {
            try {
                val entries = foodLog.getDay(date)
                if (gen != loadSeq) return@launch  // superseded by a newer load
                cachedFoods = entries.filterNot { it.isMedicine }
                cachedMeds = entries.filter { it.isMedicine }
                hasLoaded = true
                rebuildSummary()
                _state.update { it.copy(loading = false, refreshing = false) }
            } catch (e: Exception) {
                if (gen != loadSeq) return@launch
                _state.update { it.copy(loading = false, refreshing = false, error = e.message ?: "load failed") }
            }
        }
    }

    fun changeDay(offset: Int) {
        _state.update { it.copy(date = it.date.plusDays(offset.toLong())) }
        load(initial = true)
    }

    fun deleteEntry(entry: LogEntry) {
        viewModelScope.launch { runCatching { foodLog.delete(entry) } }
    }

    /**
     * Write a local override of a log entry back to `daily-log`. Does not
     * touch the food library. [onSuccess] runs on the main thread after Couch
     * accepts the PUT (used to close the editor).
     */
    fun updateEntry(entry: LogEntry, onSuccess: () -> Unit = {}) {
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                foodLog.update(entry)
                _state.update { it.copy(saving = false) }
                _messages.trySend("Updated ${entry.name}")
                onSuccess()
            } catch (e: Exception) {
                _state.update { it.copy(saving = false) }
                _messages.trySend("Save failed: ${e.message}")
            }
        }
    }

    /** Delete several log entries (bulk delete from selection mode). */
    fun deleteEntries(entries: List<LogEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            for (entry in entries) {
                runCatching { foodLog.delete(entry) }
            }
        }
    }

    /** Persist new daily targets; the settings flow re-renders the UI. */
    fun setTargets(targets: Targets) {
        settings.setTargets(targets)
    }
}
