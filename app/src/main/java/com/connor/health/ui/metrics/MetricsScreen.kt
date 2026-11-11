package com.connor.health.ui.metrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connor.health.data.MetricReading
import com.connor.health.data.formatMetricNum
import com.connor.health.ui.today.ChicagoZone
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricsScreen(modifier: Modifier = Modifier, vm: MetricsViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }

    state.form?.let { form ->
        MetricForm(
            form = form,
            knownTypes = state.types,
            saving = state.saving,
            vm = vm,
        )
        return
    }

    val selected = state.selectedType
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selected != null) MetricReading.label(selected) else "Metrics",
                    )
                },
                navigationIcon = {
                    if (selected != null) {
                        IconButton(onClick = vm::backToList) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = vm::load) {
                        Icon(Icons.Filled.Refresh, "Refresh")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { vm.openAdd(selected) }) {
                Icon(Icons.Filled.Add, "Add reading")
            }
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.error != null -> Text(
                    state.error!!, Modifier.align(Alignment.Center).padding(24.dp),
                    color = MaterialTheme.colorScheme.error,
                )
                selected != null -> HistoryContent(
                    type = selected,
                    history = state.history,
                    onEdit = vm::openEdit,
                    onDelete = vm::requestDelete,
                )
                state.latest.isEmpty() -> Text(
                    "No metrics yet. Tap + to add a reading.",
                    Modifier.align(Alignment.Center).padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                )
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.latest, key = { it.type }) { reading ->
                        LatestRow(reading) { vm.selectType(reading.type) }
                    }
                }
            }
        }
    }

    state.confirmDelete?.let { reading ->
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            confirmButton = {
                TextButton(onClick = vm::confirmDelete) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = vm::cancelDelete) { Text("Cancel") } },
            title = { Text("Delete this reading?") },
            text = {
                Text(
                    "${MetricReading.label(reading.type)} · ${reading.displayValue()} · " +
                        formatDateTime(reading.timestamp),
                )
            },
        )
    }
}

@Composable
private fun LatestRow(reading: MetricReading, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(MetricReading.label(reading.type), fontWeight = FontWeight.SemiBold)
                Text(
                    formatDate(reading.timestamp),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                )
            }
            Text(
                reading.displayValue(),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(end = 4.dp),
            )
            Icon(
                Icons.Filled.ChevronRight, "History",
                tint = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@Composable
private fun HistoryContent(
    type: String,
    history: List<MetricReading>,
    onEdit: (MetricReading) -> Unit,
    onDelete: (MetricReading) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (history.size >= 2) {
            item { MetricChart(history, type) }
        }
        items(history, key = { it.id }) { reading ->
            HistoryRow(reading, onEdit, onDelete)
        }
        item { Spacer(Modifier.height(64.dp)) }
    }
}

@Composable
private fun HistoryRow(
    reading: MetricReading,
    onEdit: (MetricReading) -> Unit,
    onDelete: (MetricReading) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(reading.displayValue(), fontWeight = FontWeight.SemiBold)
                Text(
                    formatDateTime(reading.timestamp),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                )
                if (reading.note.isNotBlank()) {
                    Text(
                        reading.note,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    )
                }
            }
            IconButton(onClick = { onEdit(reading) }) {
                Icon(Icons.Filled.Edit, "Edit", tint = MaterialTheme.colorScheme.outline)
            }
            IconButton(onClick = { onDelete(reading) }) {
                Icon(Icons.Filled.Delete, "Delete", tint = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/**
 * Minimal line chart: one line per value series (systolic + diastolic for
 * blood pressure, the amount otherwise), oldest on the left.
 */
@Composable
private fun MetricChart(history: List<MetricReading>, type: String) {
    val ascending = remember(history) { history.sortedBy { it.timestamp } }
    val series = remember(ascending, type) {
        if (type == "blood_pressure") {
            listOf(
                ascending.mapNotNull { it.systolic?.toDouble() },
                ascending.mapNotNull { it.diastolic?.toDouble() },
            ).filter { it.isNotEmpty() }
        } else {
            listOf(ascending.mapNotNull { it.amount })
        }
    }
    val allValues = series.flatten()
    if (allValues.isEmpty()) return
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outline
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                "min ${formatMetricNum(allValues.min())} · max ${formatMetricNum(allValues.max())}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            )
            Canvas(Modifier.fillMaxWidth().height(140.dp).padding(top = 6.dp)) {
                val minV = allValues.min()
                val maxV = allValues.max()
                val span = (maxV - minV).takeIf { it > 0 } ?: 1.0
                val lo = minV - span * 0.1
                val hi = maxV + span * 0.1
                fun x(i: Int, n: Int) =
                    if (n == 1) size.width / 2 else size.width * i / (n - 1)
                fun y(v: Double) =
                    size.height - ((v - lo) / (hi - lo)).toFloat() * size.height
                drawLine(grid, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), 1f)
                series.forEachIndexed { si, values ->
                    val color = if (si == 0) primary else secondary
                    val path = Path()
                    values.forEachIndexed { i, v ->
                        val px = x(i, values.size)
                        val py = y(v)
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
                    values.forEachIndexed { i, v ->
                        drawCircle(color, radius = 3.dp.toPx(), center = Offset(x(i, values.size), y(v)))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    formatDate(ascending.first().timestamp),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                )
                Text(
                    formatDate(ascending.last().timestamp),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------- form

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MetricForm(
    form: MetricFormState,
    knownTypes: List<String>,
    saving: Boolean,
    vm: MetricsViewModel,
) {
    val isNew = form.id.isBlank()
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = form.date.atStartOfDay(ZoneOffset.UTC)
            .toInstant().toEpochMilli(),
    )
    val timePickerState = rememberTimePickerState(
        initialHour = form.time.hour,
        initialMinute = form.time.minute,
        is24Hour = false,
    )
    val typeOptions = remember(knownTypes, form.type) {
        (MetricReading.KNOWN_TYPES + knownTypes + form.type).distinct()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "Add reading" else "Edit reading") },
                navigationIcon = {
                    IconButton(onClick = vm::cancelForm) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    TextButton(onClick = vm::saveForm, enabled = !saving) {
                        Text("Save", fontWeight = FontWeight.Bold)
                    }
                },
            )
        },
    ) { inner ->
        Column(
            Modifier.padding(inner).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Type", fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in typeOptions) {
                    FilterChip(
                        selected = form.type == t,
                        onClick = { vm.setFormType(t) },
                        label = { Text(MetricReading.label(t)) },
                    )
                }
            }
            if (form.type == "blood_pressure") {
                OutlinedTextField(
                    value = form.systolic,
                    onValueChange = { vm.setFormSystolic(it.filter { c -> c.isDigit() }.take(3)) },
                    label = { Text("Systolic (mmHg)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = form.diastolic,
                    onValueChange = { vm.setFormDiastolic(it.filter { c -> c.isDigit() }.take(3)) },
                    label = { Text("Diastolic (mmHg)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                val suffix = MetricReading.unitSuffix(form.type)
                OutlinedTextField(
                    value = form.amount,
                    onValueChange = vm::setFormAmount,
                    label = { Text(if (suffix.isEmpty()) "Amount" else "Amount ($suffix)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(form.date.format(DateTimeFormatter.ofPattern("MMM d, yyyy")))
                }
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(form.time.format(DateTimeFormatter.ofPattern("h:mm a")))
                }
            }
            OutlinedTextField(
                value = form.note,
                onValueChange = vm::setFormNote,
                label = { Text("Note (optional)") },
                singleLine = false,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { ms ->
                        vm.setFormDate(
                            Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate(),
                        )
                    }
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = datePickerState, showModeToggle = false)
        }
    }

    if (showTimePicker) {
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    vm.setFormTime(
                        java.time.LocalTime.of(timePickerState.hour, timePickerState.minute),
                    )
                    showTimePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            },
            title = { Text("Time") },
            text = { TimePicker(state = timePickerState) },
        )
    }
}

private fun formatDate(iso: String): String = runCatching {
    ZonedDateTime.ofInstant(Instant.parse(iso), ChicagoZone)
        .format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
}.getOrDefault(iso)

private fun formatDateTime(iso: String): String = runCatching {
    ZonedDateTime.ofInstant(Instant.parse(iso), ChicagoZone)
        .format(DateTimeFormatter.ofPattern("MMM d, yyyy · h:mm a"))
}.getOrDefault(iso)
