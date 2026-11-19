package com.connor.health.ui.logfood

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connor.health.HealthApp
import com.connor.health.data.LibraryFood
import com.connor.health.data.Telemetry
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LogFoodUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val query: String = "",
    val foods: List<LibraryFood> = emptyList(),
    val selectedTags: Set<String> = emptySet(),
    val pending: LibraryFood? = null,
    val amount: String = "1",
    val unit: String = "",
)

class LogFoodViewModel(app: Application) : AndroidViewModel(app) {
    private val library = HealthApp.get(app).library
    private val foodLog = HealthApp.get(app).foodLog

    private val _state = MutableStateFlow(LogFoodUiState())
    val state: StateFlow<LogFoodUiState> = _state.asStateFlow()

    /** One-shot user-facing messages (snackbar), decoupled from [state]. */
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    init {
        load()
        // Fresh library data on every launch (cold + warm relaunch). loading
        // stays false when content is already shown, so the refresh swaps
        // the list in place instead of flashing a spinner.
        viewModelScope.launch {
            HealthApp.get(app).foregrounded.collect { load() }
        }
    }

    fun load() {
        _state.update { it.copy(loading = it.foods.isEmpty(), error = null) }
        viewModelScope.launch {
            try {
                val all = library.getAll()
                _state.update { it.copy(loading = false, foods = all) }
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

    /** Open the amount dialog for [food]. */
    fun openAmount(food: LibraryFood) {
        _state.update { it.copy(pending = food, amount = "1", unit = defaultUnit(food)) }
    }

    fun setAmount(a: String) = _state.update { it.copy(amount = a) }
    fun setUnit(u: String) = _state.update { it.copy(unit = u) }
    fun dismiss() = _state.update { it.copy(pending = null) }

    /** Log the pending food at the entered amount. */
    fun log() {
        val food = _state.value.pending ?: run {
            Telemetry.event("log_food_noop", mapOf("reason" to "no_pending"))
            return
        }
        val amount = _state.value.amount.trim().toDoubleOrNull()
        if (amount == null || amount <= 0) {
            Telemetry.event("log_food_noop", mapOf("name" to food.name, "reason" to "invalid_amount", "amount" to _state.value.amount))
            _messages.trySend("Enter a valid amount")
            return
        }
        val unit = _state.value.unit.trim()
        _state.update { it.copy(pending = null) }
        viewModelScope.launch {
            try {
                val entry = foodLog.log(food, amount, unit)
                Telemetry.event(
                    "log_food",
                    mapOf(
                        "name" to food.name,
                        "amount" to amount,
                        "unit" to unit,
                        "id" to entry.id,
                        "ts" to entry.timestamp,
                        "cal" to entry.calories,
                    ),
                )
                _messages.trySend("Logged ${food.name}")
            } catch (e: Exception) {
                Log.e(TAG, "log failed: ${e.message}", e)
                Telemetry.event(
                    "log_food_error",
                    mapOf(
                        "name" to food.name,
                        "amount" to amount,
                        "unit" to unit,
                        "error" to (e.message ?: e.javaClass.simpleName),
                    ),
                )
                _messages.trySend("Failed: ${e.message}")
            }
        }
    }

    /** Pull a sensible default unit out of the serving text ("1 cup (~140g)" -> "serving"). */
    private fun defaultUnit(food: LibraryFood): String {
        val s = food.serving
        if (s.isBlank()) return "serving"
        // First parenthetical, e.g. "1 bottle (500 ml)"
        val m = Regex("""[0-9.]+\s*([A-Za-z]+)""").find(s)
        return m?.groupValues?.getOrNull(1)?.lowercase()?.takeIf { it.length <= 12 } ?: "serving"
    }

    private companion object {
        const val TAG = "HealthLog"
    }
}
