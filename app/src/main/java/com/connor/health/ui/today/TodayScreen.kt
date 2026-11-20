package com.connor.health.ui.today

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connor.health.data.DaySummary
import com.connor.health.data.LibraryFood
import com.connor.health.data.LogEntry
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TodayScreen(modifier: Modifier = Modifier, vm: TodayViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<LogEntry?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }

    // Multi-select for bulk delete: long-press → Select to enter selection
    // mode, tap cards to toggle, then delete from the toolbar. Long-press →
    // Edit (or a tap) opens a per-log override; it never writes the library.
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkDelete by remember { mutableStateOf(false) }

    val summary = state.summary
    val selectedEntries = summary
        ?.let { (it.foods + it.medicines).filter { e -> e.id in selection } }
        ?: emptyList()

    // Clear selection when the viewed day changes (ids belong to another day).
    LaunchedEffect(state.date) { selection = emptySet() }

    // Pull fresh data every time this screen is shown. Food is often logged on
    // the Log tab, then the user returns here; this guarantees new entries
    // (including duplicates of an already-logged food) appear even if the
    // foodLog.changes auto-refresh signal was missed or a concurrent load raced.
    LaunchedEffect(Unit) { vm.load() }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (selection.isNotEmpty()) {
                TopAppBar(
                    title = { Text("${selection.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = { selection = emptySet() }) {
                            Icon(Icons.Filled.Close, "Clear selection")
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showBulkDelete = true },
                            enabled = selectedEntries.isNotEmpty(),
                        ) {
                            Icon(Icons.Filled.Delete, "Delete selected")
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(displayDate(state.date)) },
                    navigationIcon = {
                        IconButton(onClick = { vm.changeDay(-1) }) {
                            Icon(Icons.Filled.ChevronLeft, "Previous day")
                        }
                    },
                    actions = {
                        IconButton(onClick = { vm.load() }) {
                            Icon(Icons.Filled.Refresh, "Refresh")
                        }
                        IconButton(onClick = { vm.changeDay(1) }) {
                            Icon(Icons.Filled.ChevronRight, "Next day")
                        }
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Filled.Settings, "Settings")
                        }
                    },
                )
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
                summary != null -> DayContent(
                    summary = summary,
                    selection = selection,
                    onOpen = { editing = it },
                    onToggle = { e ->
                        selection = if (e.id in selection) selection - e.id else selection + e.id
                    },
                    onDelete = vm::deleteEntry,
                )
            }
        }
    }

    editing?.let { entry ->
        EntryEditDialog(
            entry = entry,
            saving = state.saving,
            onDismiss = { editing = null },
            onSave = { updated ->
                vm.updateEntry(updated) { editing = null }
            },
        )
    }

    if (showSettings) {
        TargetsDialog(
            current = state.summary?.targets
                ?: com.connor.health.data.Targets(com.connor.health.data.SettingsRepository.DEFAULT_TARGET_CALORIES),
            onDismiss = { showSettings = false },
            onSave = {
                vm.setTargets(it)
                showSettings = false
            },
        )
    }

    if (showBulkDelete) {
        val n = selectedEntries.size
        AlertDialog(
            onDismissRequest = { showBulkDelete = false },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteEntries(selectedEntries)
                    selection = emptySet()
                    showBulkDelete = false
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showBulkDelete = false }) { Text("Cancel") } },
            title = { Text("Delete $n ${if (n == 1) "item" else "items"}?") },
            text = { Text("Remove the selected ${if (n == 1) "entry" else "entries"} from the log.") },
        )
    }
}

@Composable
private fun TargetsDialog(
    current: com.connor.health.data.Targets,
    onDismiss: () -> Unit,
    onSave: (com.connor.health.data.Targets) -> Unit,
) {
    var calories by remember { mutableStateOf(current.calories.toString()) }
    var protein by remember { mutableStateOf(current.proteinG?.let { editNum(it) } ?: "") }
    var fat by remember { mutableStateOf(current.fatG?.let { editNum(it) } ?: "") }
    var carbs by remember { mutableStateOf(current.carbsG?.let { editNum(it) } ?: "") }
    val caloriesVal = calories.toIntOrNull()
    // A macro field is either blank (target not set) or a positive number.
    fun macroOk(s: String) = s.isBlank() || (s.toDoubleOrNull() ?: 0.0) > 0
    val valid = caloriesVal != null && caloriesVal > 0 &&
        macroOk(protein) && macroOk(fat) && macroOk(carbs)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        com.connor.health.data.Targets(
                            calories = caloriesVal!!,
                            proteinG = protein.trim().toDoubleOrNull(),
                            fatG = fat.trim().toDoubleOrNull(),
                            carbsG = carbs.trim().toDoubleOrNull(),
                        ),
                    )
                },
                enabled = valid,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Daily targets") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = calories,
                    onValueChange = { s -> calories = s.filter { it.isDigit() }.take(5) },
                    label = { Text("Calories") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = protein,
                    onValueChange = { protein = it },
                    label = { Text("Protein (g, optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = fat,
                    onValueChange = { fat = it },
                    label = { Text("Fat (g, optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = carbs,
                    onValueChange = { carbs = it },
                    label = { Text("Carbs (g, optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Leave a macro blank to clear its target.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                )
            }
        },
    )
}

@Composable
private fun DayContent(
    summary: DaySummary,
    selection: Set<String>,
    onOpen: (LogEntry) -> Unit,
    onToggle: (LogEntry) -> Unit,
    onDelete: (LogEntry) -> Unit,
) {
    val selectionMode = selection.isNotEmpty()
    // Newest first: most recent entry at the top of each section, least
    // recent at the bottom. Display order only — the stored docs, the day
    // query (FoodLogRepository.getDay still sorts ascending for the data
    // layer), and the totals are untouched. Derived here from the passed
    // summary (already the Compose-collected state) via remember, never a
    // StateFlow.value read, so recomposition tracks it (see
    // $home_repo/apps/android/learnings/compose-lazycolumn-not-updating-when-filtering).
    val foods = remember(summary) { summary.foods.sortedByDescending { it.timestamp } }
    val medicines = remember(summary) { summary.medicines.sortedByDescending { it.timestamp } }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { CaloriesRow(summary) }
        item { MacrosRow(summary) }
        if (medicines.isNotEmpty()) {
            item { SectionHeader("Medicine") }
            items(medicines, key = { it.id }) {
                EntryCard(it, it.id in selection, selectionMode, onOpen, onToggle, onDelete)
            }
        }
        item { SectionHeader("Food") }
        if (foods.isEmpty()) {
            item { Text("No food logged", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)) }
        } else {
            items(foods, key = { it.id }) {
                EntryCard(it, it.id in selection, selectionMode, onOpen, onToggle, onDelete)
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun CaloriesRow(summary: DaySummary) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Stat(
            Modifier.weight(1f), summary.targetCalories.toString(), "target",
            bg = MaterialTheme.colorScheme.primaryContainer,
            fg = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Stat(
            Modifier.weight(1f), summary.totalCalories.toInt().toString(), "consumed",
            bg = MaterialTheme.colorScheme.surfaceVariant, fg = MaterialTheme.colorScheme.onSurface,
        )
        val over = summary.remaining < 0
        Stat(
            Modifier.weight(1f),
            Math.abs(summary.remaining).toInt().toString(),
            if (over) "over" else "remaining",
            bg = MaterialTheme.colorScheme.surface,
            fg = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun Stat(modifier: Modifier, number: String, label: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = bg),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(number, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = fg)
            Text(
                label, fontSize = 11.sp, color = fg.copy(alpha = 0.8f),
                letterSpacing = 0.8.sp,
            )
        }
    }
}

@Composable
private fun MacrosRow(summary: DaySummary) {
    // (label, nutrient key, grams eaten, color) — protein/fat/carbs also show
    // progress against their target when one is set.
    val items = listOf(
        MacroItem("protein", "protein_g", summary.protein, com.connor.health.ui.theme.Protein),
        MacroItem("fat", "fat_g", summary.fat, com.connor.health.ui.theme.Fat),
        MacroItem("carbs", "carbs_g", summary.carbs, com.connor.health.ui.theme.Carbs),
        MacroItem("fiber", "fiber_g", summary.fiber, com.connor.health.ui.theme.Fiber),
        MacroItem("sugar", "sugar_g", summary.sugar, com.connor.health.ui.theme.Sugar),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        for (item in items) {
            MacroChip(
                Modifier.weight(1f), item.label, item.grams,
                summary.targets.forNutrient(item.key), item.color,
            )
        }
    }
}

private data class MacroItem(
    val label: String,
    val key: String,
    val grams: Double,
    val color: androidx.compose.ui.graphics.Color,
)

@Composable
private fun MacroChip(
    modifier: Modifier,
    label: String,
    grams: Double,
    target: Double?,
    color: androidx.compose.ui.graphics.Color,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(color))
            Column(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("${grams.toInt()}g", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                if (target != null && target > 0) {
                    Text(
                        "of ${target.toInt()}g", fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    )
                    val frac = (grams / target).toFloat().coerceIn(0f, 1f)
                    Box(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp)
                            .height(3.dp).background(color.copy(alpha = 0.25f)),
                    ) {
                        Box(
                            Modifier.fillMaxWidth(frac).height(3.dp).background(color),
                        )
                    }
                }
                Text(
                    label, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    letterSpacing = 0.6.sp,
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f), letterSpacing = 1.sp,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryCard(
    entry: LogEntry,
    selected: Boolean,
    selectionMode: Boolean,
    onOpen: (LogEntry) -> Unit,
    onToggle: (LogEntry) -> Unit,
    onDelete: (LogEntry) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                       else MaterialTheme.colorScheme.onSurface
    Box {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { if (selectionMode) onToggle(entry) else onOpen(entry) },
                    onLongClick = {
                        if (selectionMode) onToggle(entry) else menuOpen = true
                    },
                ),
            colors = CardDefaults.cardColors(
                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                                 else MaterialTheme.colorScheme.surface,
            ),
            shape = RoundedCornerShape(8.dp),
            border = androidx.compose.foundation.BorderStroke(
                if (selected) 2.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            ),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(entry.name, fontWeight = FontWeight.SemiBold, color = contentColor)
                    Text(
                        entry.metaLine(),
                        fontSize = 12.sp,
                        color = contentColor.copy(alpha = 0.8f),
                    )
                }
                if (selectionMode) {
                    Icon(
                        if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                        contentDescription = if (selected) "Selected" else "Not selected",
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    )
                } else {
                    IconButton(onClick = { onDelete(entry) }) {
                        Icon(Icons.Filled.Delete, "Delete", tint = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
        ScreenCenteredMenu(expanded = menuOpen, onDismiss = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text("Edit") },
                onClick = { menuOpen = false; onOpen(entry) },
            )
            DropdownMenuItem(
                text = { Text("Select") },
                onClick = { menuOpen = false; onToggle(entry) },
            )
        }
    }
}

/**
 * Long-press menu that stays under the item but is centered on the screen so
 * either thumb can reach it. Material [DropdownMenu] anchors to the parent's
 * start edge, which on a full-width card is the left of the display.
 */
@Composable
private fun ScreenCenteredMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!expanded) return
    val positionProvider = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val x = ((windowSize.width - popupContentSize.width) / 2)
                    .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
                var y = anchorBounds.bottom
                if (y + popupContentSize.height > windowSize.height) {
                    y = (anchorBounds.top - popupContentSize.height).coerceAtLeast(0)
                }
                return IntOffset(x, y)
            }
        }
    }
    Popup(
        onDismissRequest = onDismiss,
        popupPositionProvider = positionProvider,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            tonalElevation = 3.dp,
            shadowElevation = 8.dp,
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun EntryEditDialog(
    entry: LogEntry,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (LogEntry) -> Unit,
) {
    var name by remember(entry.id, entry.rev) { mutableStateOf(entry.name) }
    var amount by remember(entry.id, entry.rev) { mutableStateOf(editNum(entry.amount)) }
    var unit by remember(entry.id, entry.rev) { mutableStateOf(entry.unit) }
    var nutritionTouched by remember(entry.id, entry.rev) { mutableStateOf(false) }
    val nutrition = remember(entry.id, entry.rev) {
        mutableStateMapOf<String, String>().apply {
            for (key in LibraryFood.EDITABLE_NUTRIENTS) {
                entry.nutrition[key]?.let { put(key, editNum(it)) }
            }
        }
    }
    val amountVal = amount.trim().toDoubleOrNull()
    val amountOk = amountVal != null && amountVal > 0
    val previewCals = when {
        entry.isMedicine || !amountOk || entry.amount <= 0.0 -> null
        nutritionTouched -> nutrition["calories"]?.trim()?.toDoubleOrNull()
        else -> entry.calories * (amountVal!! / entry.amount)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = amountOk && name.isNotBlank() && !saving,
                onClick = {
                    onSave(buildLogEdit(entry, name, amount, unit, nutrition.toMap(), nutritionTouched))
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancel") } },
        title = { Text("Edit log entry") },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Saves to today's log only — the food library is unchanged.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Amount") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = unit,
                    onValueChange = { unit = it },
                    label = { Text("Unit") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!entry.isMedicine) {
                    Text(
                        "Nutrition (this entry)",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    )
                    for (key in LibraryFood.EDITABLE_NUTRIENTS) {
                        val suffix = LibraryFood.unit(key).let { if (it.isEmpty()) "" else " ($it)" }
                        OutlinedTextField(
                            value = nutrition[key].orEmpty(),
                            onValueChange = { nutrition[key] = it; nutritionTouched = true },
                            label = { Text("${LibraryFood.label(key)}$suffix") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    previewCals?.let { cals ->
                        Text(
                            "≈ ${formatNum(cals)} cal",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                        )
                    }
                }
            }
        },
    )
}

/**
 * Build the saved [LogEntry]. Nutrition on the log is the **total** for the
 * entry. Changing amount without editing macros scales the stored totals;
 * editing a macro field treats those numbers as the new totals as-is.
 */
private fun buildLogEdit(
    entry: LogEntry,
    name: String,
    amountText: String,
    unit: String,
    nutritionEdits: Map<String, String>,
    nutritionTouched: Boolean,
): LogEntry {
    val newAmount = amountText.trim().toDoubleOrNull()?.takeIf { it > 0 } ?: entry.amount
    val nutrition = entry.nutrition.toMutableMap()
    if (!nutritionTouched && entry.amount > 0.0 && newAmount != entry.amount) {
        val ratio = newAmount / entry.amount
        for ((k, v) in nutrition.toList()) nutrition[k] = v * ratio
    } else if (nutritionTouched) {
        for (key in LibraryFood.EDITABLE_NUTRIENTS) {
            val v = nutritionEdits[key]?.trim()?.toDoubleOrNull()
            if (v != null) nutrition[key] = v else nutrition.remove(key)
        }
    }
    return entry.copy(
        name = name.trim().ifBlank { entry.name },
        amount = newAmount,
        unit = unit.trim(),
        nutrition = nutrition,
    )
}

/** Editor-facing number format (up to 2 decimals, no trailing zeros). */
private fun editNum(d: Double): String =
    if (d == d.toInt().toDouble()) d.toInt().toString()
    else "%.2f".format(d).trimEnd('0').trimEnd('.')

private fun LogEntry.metaLine(): String {
    val cals = if (isMedicine) "" else "${formatNum(calories)} cal · "
    return "$cals${formatAmount(amount)} $unit · ${formatTime(timestamp)}"
}

private fun formatAmount(a: Double): String =
    if (a == a.toInt().toDouble()) a.toInt().toString() else formatNum(a)

private fun formatNum(d: Double): String =
    if (d == d.toInt().toDouble()) d.toInt().toString()
    else "%.1f".format(d).trimEnd('0').trimEnd('.')

private fun formatTime(iso: String): String {
    return runCatching {
        val instant = java.time.Instant.parse(iso)
        java.time.ZonedDateTime.ofInstant(instant, ChicagoZone)
            .format(DateTimeFormatter.ofPattern("h:mm a"))
    }.getOrDefault(iso)
}

private fun displayDate(date: LocalDate): String {
    val today = LocalDate.now(ChicagoZone)
    val base = date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
    return when (date) {
        today -> "$base (Today)"
        today.minusDays(1) -> "$base (Yesterday)"
        else -> base
    }
}
