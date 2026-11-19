package com.connor.health.ui.metrics

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connor.health.HealthApp
import com.connor.health.data.FoodLogRepository
import com.connor.health.data.MetricReading
import com.connor.health.data.formatMetricNum
import com.connor.health.ui.today.ChicagoZone
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** Editable form state for one reading; a blank [id] means "new reading". */
data class MetricFormState(
    val id: String = "",
    val rev: String = "",
    val type: String = "weight",
    val amount: String = "",
    val systolic: String = "",
    val diastolic: String = "",
    val unit: String? = MetricReading.fixedUnit("weight"),
    val date: LocalDate = LocalDate.now(ChicagoZone),
    val time: LocalTime = LocalTime.now(ChicagoZone),
    val note: String = "",
)

data class MetricsUiState(
    val loading: Boolean = true,
    val error: String? = null,
    /** Types present in the DB (for the form's type choices). */
    val types: List<String> = emptyList(),
    /** One most-recent reading per type: weight first, then alphabetical. */
    val latest: List<MetricReading> = emptyList(),
    val selectedType: String? = null,
    /** Readings of [selectedType], newest first. */
    val history: List<MetricReading> = emptyList(),
    val form: MetricFormState? = null,
    val saving: Boolean = false,
    val confirmDelete: MetricReading? = null,
)

class MetricsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = HealthApp.get(app).metrics

    private val _state = MutableStateFlow(MetricsUiState())
    val state: StateFlow<MetricsUiState> = _state.asStateFlow()

    /** One-shot user-facing messages (snackbar), decoupled from [state]. */
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    /** All readings as last loaded, newest first; landing/history derive from it. */
    private var all: List<MetricReading> = emptyList()

    init {
        load()
        // Fresh readings on every launch (cold + warm relaunch); loading
        // stays false when content is already shown, so the refresh swaps
        // the list in place instead of flashing a spinner.
        viewModelScope.launch {
            HealthApp.get(app).foregrounded.collect { load() }
        }
    }

    fun load() {
        _state.update { it.copy(loading = it.latest.isEmpty(), error = null) }
        viewModelScope.launch {
            try {
                all = repo.getAll()
                _state.update { s ->
                    s.copy(
                        loading = false,
                        types = all.map { it.type }.distinct().sorted(),
                        latest = latestOf(all),
                        history = s.selectedType?.let { t -> all.filter { r -> r.type == t } }
                            ?: emptyList(),
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "load failed") }
            }
        }
    }

    private fun latestOf(readings: List<MetricReading>): List<MetricReading> =
        readings.groupBy { it.type }.values
            .mapNotNull { rs -> rs.maxByOrNull { it.timestamp } }
            .sortedWith(compareBy({ if (it.type == "weight") 0 else 1 }, { it.type }))

    fun selectType(type: String) = _state.update {
        it.copy(selectedType = type, history = all.filter { r -> r.type == type })
    }

    fun backToList() = _state.update { it.copy(selectedType = null, history = emptyList()) }

    // -- add / edit form ----------------------------------------------------

    fun openAdd(prefillType: String? = null) {
        val type = prefillType ?: _state.value.selectedType ?: "weight"
        _state.update {
            it.copy(
                form = MetricFormState(
                    type = type,
                    unit = MetricReading.fixedUnit(type),
                ),
            )
        }
    }

    fun openEdit(reading: MetricReading) {
        val zoned = runCatching {
            ZonedDateTime.ofInstant(Instant.parse(reading.timestamp), ChicagoZone)
        }.getOrNull()
        _state.update {
            it.copy(
                form = MetricFormState(
                    id = reading.id,
                    rev = reading.rev,
                    type = reading.type,
                    amount = reading.amount?.let { a -> formatMetricNum(a) } ?: "",
                    systolic = reading.systolic?.toString() ?: "",
                    diastolic = reading.diastolic?.toString() ?: "",
                    unit = reading.unit,
                    date = zoned?.toLocalDate() ?: LocalDate.now(ChicagoZone),
                    time = zoned?.toLocalTime() ?: LocalTime.now(ChicagoZone),
                    note = reading.note,
                ),
            )
        }
    }

    fun cancelForm() = _state.update { it.copy(form = null) }

    private fun formUpdate(f: (MetricFormState) -> MetricFormState) =
        _state.update { s -> s.form?.let { s.copy(form = f(it)) } ?: s }

    fun setFormType(type: String) = formUpdate {
        it.copy(type = type, unit = MetricReading.fixedUnit(type) ?: it.unit)
    }

    fun setFormAmount(v: String) = formUpdate { it.copy(amount = v) }
    fun setFormSystolic(v: String) = formUpdate { it.copy(systolic = v) }
    fun setFormDiastolic(v: String) = formUpdate { it.copy(diastolic = v) }
    fun setFormDate(d: LocalDate) = formUpdate { it.copy(date = d) }
    fun setFormTime(t: LocalTime) = formUpdate { it.copy(time = t) }
    fun setFormNote(v: String) = formUpdate { it.copy(note = v) }

    fun saveForm() {
        val form = _state.value.form ?: return
        val reading = buildReading(form) ?: run {
            _messages.trySend(
                if (form.type == "blood_pressure") "Enter systolic and diastolic"
                else "Enter a valid amount",
            )
            return
        }
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                if (form.id.isBlank()) repo.add(reading) else repo.update(reading)
                _state.update { it.copy(saving = false, form = null) }
                _messages.trySend("Saved ${MetricReading.label(reading.type)}")
                load()
            } catch (e: Exception) {
                _state.update { it.copy(saving = false) }
                _messages.trySend("Save failed: ${e.message}")
            }
        }
    }

    /** Assemble the stored reading from the form; null when values are invalid. */
    private fun buildReading(form: MetricFormState): MetricReading? {
        val instant = ZonedDateTime.of(form.date, form.time, ChicagoZone).toInstant()
        val ts = FoodLogRepository.isoNow(instant)
        return if (form.type == "blood_pressure") {
            val sys = form.systolic.trim().toIntOrNull()?.takeIf { it > 0 } ?: return null
            val dia = form.diastolic.trim().toIntOrNull()?.takeIf { it > 0 } ?: return null
            MetricReading(
                id = form.id, rev = form.rev, type = form.type, timestamp = ts,
                systolic = sys, diastolic = dia, note = form.note.trim(),
            )
        } else {
            val amount = form.amount.trim().toDoubleOrNull()?.takeIf { it > 0 } ?: return null
            MetricReading(
                id = form.id, rev = form.rev, type = form.type, timestamp = ts,
                amount = amount,
                unit = MetricReading.fixedUnit(form.type) ?: form.unit,
                note = form.note.trim(),
            )
        }
    }

    // -- delete ---------------------------------------------------------------

    fun requestDelete(reading: MetricReading) = _state.update { it.copy(confirmDelete = reading) }

    fun cancelDelete() = _state.update { it.copy(confirmDelete = null) }

    fun confirmDelete() {
        val reading = _state.value.confirmDelete ?: return
        _state.update { it.copy(confirmDelete = null) }
        viewModelScope.launch {
            try {
                repo.delete(reading)
                _messages.trySend("Deleted ${MetricReading.label(reading.type)} reading")
                load()
            } catch (e: Exception) {
                _messages.trySend("Delete failed: ${e.message}")
            }
        }
    }
}
