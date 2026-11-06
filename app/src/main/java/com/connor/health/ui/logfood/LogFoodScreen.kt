package com.connor.health.ui.logfood

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
fun LogFoodScreen(modifier: Modifier = Modifier, vm: LogFoodViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text("Log a food") }) },
        snackbarHost = { SnackbarHost(snackbar) },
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
                            FoodRow(food) { vm.openAmount(food) }
                        }
                    }
                }
            }
        }
    }

    state.pending?.let { food ->
        AmountDialog(
            food = food,
            amount = state.amount,
            unit = state.unit,
            onAmount = vm::setAmount,
            onUnit = vm::setUnit,
            onConfirm = vm::log,
            onDismiss = vm::dismiss,
        )
    }
}

@Composable
private fun FoodRow(food: LibraryFood, onClick: () -> Unit) {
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
                Text(food.name, fontWeight = FontWeight.SemiBold)
                val sub = buildString {
                    if (food.serving.isNotBlank()) append(food.serving)
                    val cals = food.nutrition["calories"]?.toInt()
                    if (cals != null) {
                        if (isNotEmpty()) append(" · ")
                        append("$cals cal")
                    }
                }
                if (sub.isNotBlank()) {
                    Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
                }
            }
            Box(
                Modifier.size(36.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        androidx.compose.foundation.shape.CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Add, "Log",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmountDialog(
    food: LibraryFood,
    amount: String,
    unit: String,
    onAmount: (String) -> Unit,
    onUnit: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(food.name) },
        text = {
            Column {
                if (food.serving.isNotBlank()) {
                    Text(
                        "Per serving: ${food.serving}",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedTextField(
                    value = amount,
                    onValueChange = onAmount,
                    label = { Text("Amount (servings)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = unit,
                    onValueChange = onUnit,
                    label = { Text("Unit") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                food.nutrition["calories"]?.let { cals ->
                    val total = (amount.toDoubleOrNull() ?: 0.0) * cals
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "≈ ${total.toInt()} cal",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Log it") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
