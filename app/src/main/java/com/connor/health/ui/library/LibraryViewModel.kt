package com.connor.health.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connor.health.HealthApp
import com.connor.health.data.LibraryFood
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The library is read-only (its source of truth is the org files in the
 * notes, synced into `food-catalog`). This screen browses/searches
 * the catalog and logs a tapped food to `daily-log`, exactly like the
 * Log tab does. There is no create/edit/delete here.
 */
data class LibraryUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val query: String = "",
    val foods: List<LibraryFood> = emptyList(),
    val selectedTags: Set<String> = emptySet(),
    val pending: LibraryFood? = null,
    val amount: String = "1",
    val unit: String = "",
)

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = HealthApp.get(app).library
    private val foodLog = HealthApp.get(app).foodLog

    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    /** One-shot user-facing messages (snackbar), decoupled from [state]. */
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    init {
        load()
        // Fresh catalog on every launch (cold + warm relaunch); loading stays
        // false when content is already shown, so the refresh swaps the list
        // in place instead of flashing a spinner.
        viewModelScope.launch {
            HealthApp.get(app).foregrounded.collect { load() }
        }
    }

    fun load() {
        _state.update { it.copy(loading = it.foods.isEmpty(), error = null) }
        viewModelScope.launch {
            try {
                _state.update { it.copy(loading = false, foods = repo.getAll()) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "load failed") }
            }
        }
    }

    fun setQuery(q: String) = _state.update { it.copy(query = q) }

    /** Toggle membership of [tag] in the active tag filter. */
    fun toggleTag(tag: String) = _state.update {
        val next = if (tag in it.selectedTags) it.selectedTags - tag else it.selectedTags + tag
        it.copy(selectedTags = next)
    }

    /** Open the amount dialog for [food] (tap-to-log). */
    fun openAmount(food: LibraryFood) {
        _state.update { it.copy(pending = food, amount = "1", unit = defaultUnit(food)) }
    }

    fun setAmount(a: String) = _state.update { it.copy(amount = a) }
    fun setUnit(u: String) = _state.update { it.copy(unit = u) }
    fun dismiss() = _state.update { it.copy(pending = null) }

    /** Log the pending food at the entered amount to `daily-log`. */
    fun log() {
        val food = _state.value.pending ?: return
        val amount = _state.value.amount.trim().toDoubleOrNull()
        if (amount == null || amount <= 0) {
            _messages.trySend("Enter a valid amount")
            return
        }
        val unit = _state.value.unit.trim()
        _state.update { it.copy(pending = null) }
        viewModelScope.launch {
            try {
                foodLog.log(food, amount, unit)
                _messages.trySend("Logged ${food.name}")
            } catch (e: Exception) {
                _messages.trySend("Failed: ${e.message}")
            }
        }
    }

    /** Pull a sensible default unit out of the serving text ("1 cup (~140g)" -> "cup"). */
    private fun defaultUnit(food: LibraryFood): String {
        val s = food.serving
        if (s.isBlank()) return "serving"
        val m = Regex("""[0-9.]+\s*([A-Za-z]+)""").find(s)
        return m?.groupValues?.getOrNull(1)?.lowercase()?.takeIf { it.length <= 12 } ?: "serving"
    }
}
