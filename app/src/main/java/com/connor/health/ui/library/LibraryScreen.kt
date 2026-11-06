package com.connor.health.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connor.health.data.LibraryFood

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(modifier: Modifier = Modifier, vm: LibraryViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }

    state.editing?.let { editing ->
        LibraryEditor(
            food = editing,
            saving = state.saving,
            isNew = editing.id.isBlank(),
            onSave = vm::save,
            onDelete = vm::delete,
            onCancel = vm::cancelEdit,
        )
        return
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text("Food library") }) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = vm::beginNew) {
                Icon(Icons.Filled.Add, "Add food")
            }
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize()) {
            OutlinedTextField(
                value = state.query,
                onValueChange = vm::setQuery,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search library…") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
            val tags = remember(state.foods) {
                state.foods.flatMap { it.tags }.filter { it.isNotBlank() }.distinct().sorted()
            }
            if (tags.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tags.forEach { tag ->
                        FilterChip(
                            selected = tag in state.selectedTags,
                            onClick = { vm.toggleTag(tag) },
                            label = { Text(tag) },
                        )
                    }
                }
            }
            // Derive the filtered list from the Compose-collected state (not the VM's
            // StateFlow.value, which Compose can't observe). Keying remember on
            // query/tags/foods guarantees a recompute on every keystroke.
            val filtered = remember(state.foods, state.query, state.selectedTags) {
                val q = state.query.trim().lowercase()
                val tags = state.selectedTags
                state.foods.filter { f ->
                    val matchesTags = tags.isEmpty() || tags.all { it in f.tags }
                    val matchesQuery = q.isEmpty() ||
                        f.name.lowercase().contains(q) ||
                        f.aliases.any { it.lowercase().contains(q) } ||
                        f.type.lowercase() == q ||
                        f.tags.any { it.lowercase().contains(q) }
                    matchesTags && matchesQuery
                }
            }
            Box(Modifier.fillMaxSize()) {
                when {
                    state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    state.error != null -> Text(
                        state.error!!, Modifier.align(Alignment.Center).padding(24.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                    else -> LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 16.dp, vertical = 4.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filtered, key = { it.id }) { food ->
                            LibraryRow(food) { vm.beginEdit(food) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryRow(food: LibraryFood, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(food.name.ifBlank { "(untitled)" }, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TypeBadge(food.type)
            }
            val sub = buildString {
                if (food.serving.isNotBlank()) append(food.serving)
                food.nutrition["calories"]?.let {
                    if (isNotEmpty()) append(" · ")
                    append("${it.toInt()} cal/serving")
                }
            }
            if (sub.isNotBlank()) {
                Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
            }
        }
    }
}

@Composable
private fun TypeBadge(type: String) {
    Text(
        type.uppercase(),
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        letterSpacing = 0.8.sp,
    )
}

// ---------------------------------------------------------------------- editor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LibraryEditor(
    food: LibraryFood,
    saving: Boolean,
    isNew: Boolean,
    onSave: (LibraryFood) -> Unit,
    onDelete: (LibraryFood) -> Unit,
    onCancel: () -> Unit,
) {
    var name by remember(food.id) { mutableStateOf(food.name) }
    var type by remember(food.id) { mutableStateOf(if (food.type.isBlank()) "food" else food.type) }
    var serving by remember(food.id) { mutableStateOf(food.serving) }
    var description by remember(food.id) { mutableStateOf(food.description) }
    var aliasesText by remember(food.id) { mutableStateOf(food.aliases.joinToString(", ")) }
    var source by remember(food.id) { mutableStateOf(food.nutritionSource) }
    var maxDosage by remember(food.id) { mutableStateOf(food.maxDosage) }
    var restaurant by remember(food.id) { mutableStateOf(food.restaurant) }
    var notes by remember(food.id) { mutableStateOf(food.notes) }
    val nutrition = remember(food.id) {
        mutableStateMapOf<String, String>().apply {
            food.nutrition.forEach { (k, v) -> put(k, fmtNum(v)) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "New food" else food.name.ifBlank { "Edit food" }) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val built = build(food, name, type, serving, description, aliasesText,
                            source, maxDosage, restaurant, notes, nutrition.toMap())
                        onSave(built)
                    }, enabled = !saving) {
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
            Field("Name", name) { name = it }
            Text("Type", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in listOf("food", "meal", "ingredient", "medicine")) {
                    FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t) })
                }
            }
            Field("Serving", serving) { serving = it }
            Field("Description", description) { description = it }
            Field("Aliases (comma-separated)", aliasesText) { aliasesText = it }

            if (type == "medicine") {
                Field("Max dosage", maxDosage) { maxDosage = it }
            } else {
                Text(
                    "Nutrition (per serving)", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                )
                for (key in LibraryFood.EDITABLE_NUTRIENTS) {
                    val label = "${LibraryFood.label(key)}${LibraryFood.unit(key).let { if (it.isEmpty()) "" else " ($it)" }}"
                    Field(label, nutrition[key].orEmpty(), numeric = true) { nutrition[key] = it }
                }
            }

            Field("Nutrition source", source) { source = it }
            Field("Restaurant", restaurant) { restaurant = it }
            Field("Notes", notes, singleLine = false) { notes = it }

            if (!isNew) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().clickable { onDelete(food) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.padding(end = 8.dp))
                    Text("Delete this entry", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    singleLine: Boolean = true,
    numeric: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = singleLine,
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        shape = RoundedCornerShape(10.dp),
    )
}

/** Assemble the saved [LibraryFood] from the editor's field values. */
private fun build(
    base: LibraryFood,
    name: String, type: String, serving: String, description: String,
    aliasesText: String, source: String, maxDosage: String, restaurant: String,
    notes: String, nutritionEdits: Map<String, String>,
): LibraryFood {
    val nutrition = base.nutrition.toMutableMap()
    for (key in LibraryFood.EDITABLE_NUTRIENTS) {
        val v = nutritionEdits[key]?.trim()?.toDoubleOrNull()
        if (v != null) nutrition[key] = v else nutrition.remove(key)
    }
    return base.copy(
        name = name.trim(),
        type = type,
        serving = serving.trim(),
        description = description.trim(),
        aliases = aliasesText.split(",").map { it.trim() }.filter { it.isNotEmpty() },
        nutrition = nutrition,
        nutritionSource = source.trim(),
        maxDosage = maxDosage.trim(),
        restaurant = restaurant.trim(),
        notes = notes.trim(),
    )
}

private fun fmtNum(d: Double): String =
    if (d == d.toInt().toDouble()) d.toInt().toString()
    else ("%.2f".format(d)).trimEnd('0').trimEnd('.')
