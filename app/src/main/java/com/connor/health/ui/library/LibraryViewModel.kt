package com.connor.health.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connor.health.HealthApp
import com.connor.health.data.LibraryFood
import com.connor.health.data.LibraryRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * `editing` is non-null while an editor is open. A blank [LibraryFood] (blank
 * id) means "create new".
 */
data class LibraryUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val query: String = "",
    val foods: List<LibraryFood> = emptyList(),
    val selectedTags: Set<String> = emptySet(),
    val editing: LibraryFood? = null,
    val saving: Boolean = false,
)

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val repo: LibraryRepository = HealthApp.get(app).library

    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    /** One-shot user-facing messages (snackbar), decoupled from [state]. */
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    init { load() }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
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

    fun beginNew() {
        _state.update {
            it.copy(editing = LibraryFood(
                id = "", rev = "", name = "", type = "food",
                serving = "", description = "", aliases = emptyList(),
                nutrition = emptyMap(), nutritionSource = "", restaurant = "",
                ingredients = emptyList(), maxDosage = "", tags = emptyList(), notes = "",
            ))
        }
    }

    fun beginEdit(food: LibraryFood) = _state.update { it.copy(editing = food) }

    fun cancelEdit() = _state.update { it.copy(editing = null) }

    fun save(food: LibraryFood) {
        if (food.name.isBlank()) {
            _messages.trySend("Name is required")
            return
        }
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                repo.save(food)
                _state.update { it.copy(saving = false, editing = null) }
                _messages.trySend("Saved ${food.name}")
                load()
            } catch (e: Exception) {
                _state.update { it.copy(saving = false) }
                _messages.trySend("Save failed: ${e.message}")
            }
        }
    }

    fun delete(food: LibraryFood) {
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                repo.delete(food)
                _state.update { it.copy(saving = false, editing = null) }
                _messages.trySend("Deleted ${food.name}")
                load()
            } catch (e: Exception) {
                _state.update { it.copy(saving = false) }
                _messages.trySend("Delete failed: ${e.message}")
            }
        }
    }
}
