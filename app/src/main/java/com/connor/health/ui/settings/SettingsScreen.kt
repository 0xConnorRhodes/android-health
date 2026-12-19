package com.connor.health.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.connor.health.BuildConfig
import com.connor.health.HealthApp

/**
 * Settings: the CouchDB connection (server URL, username, password,
 * database-name prefix) and the local diagnostics toggle. The connection is
 * configured once here and survives app updates; the password is stored
 * Keystore-encrypted and never comes back to the screen. Nothing is baked
 * into the build, so this form is the only place a server is ever named.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    app: HealthApp,
    modifier: Modifier = Modifier,
    standalone: Boolean = false,
    pendingImportUri: String? = null,
) {
    val store = app.settingsStore
    val url by store.couchUrl.collectAsState()
    val user by store.couchUser.collectAsState()
    val prefix by store.dbPrefix.collectAsState()
    val hasStoredPassword by store.couchPassword.collectAsState()
    val diagnosticsOn by store.diagnosticsEnabled.collectAsState()

    // Fields are seeded from the store once; the Save button writes them all.
    // The password field starts blank: saving without retyping it keeps the
    // stored one.
    var urlField by remember(url) { mutableStateOf(url) }
    var userField by remember(user) { mutableStateOf(user) }
    var prefixField by remember(prefix) { mutableStateOf(prefix) }
    var passwordField by remember(hasStoredPassword) { mutableStateOf("") }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (!standalone) {
                TopAppBar(title = { Text("Settings") })
            } else {
                // The first-run surface: until the connection is configured,
                // this screen IS the app, so it has no back navigation.
                TopAppBar(title = { Text("Connect Health") })
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            ImportSection(store = store, pendingUri = pendingImportUri)

            Spacer(Modifier.height(16.dp))

            if (standalone) {
                Text(
                    "Health reads and writes your food log, food catalog, metric " +
                        "readings, and daily targets through a CouchDB database of " +
                        "your own. Enter your server's details below; the data tabs " +
                        "appear as soon as every field is set.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
            }

            Text("CouchDB connection", style = MaterialTheme.typography.titleSmall)
            Text(
                "Four databases are used, named <prefix>food-log, " +
                    "<prefix>food-library, <prefix>metrics, and <prefix>app-settings " +
                    "for the prefix below. They are created if missing.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = urlField,
                onValueChange = { urlField = it },
                label = { Text("Server URL") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrect = false),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            OutlinedTextField(
                value = prefixField,
                onValueChange = { prefixField = it },
                label = { Text("Database prefix") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrect = false),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            OutlinedTextField(
                value = userField,
                onValueChange = { userField = it },
                label = { Text("Username") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrect = false),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            OutlinedTextField(
                value = passwordField,
                onValueChange = { passwordField = it },
                label = {
                    Text(
                        if (hasStoredPassword.isBlank()) "Password"
                        else "Password (stored; type to replace)",
                    )
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            val configured by store.configured.collectAsState()
            Text(
                if (configured) "Configured, connected" else "Not configured",
                style = MaterialTheme.typography.bodySmall,
                color = if (configured) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            TextButton(onClick = {
                store.setCouchUrl(urlField)
                store.setDbPrefix(prefixField)
                store.setCouchUser(userField)
                if (passwordField.isNotEmpty()) store.setCouchPassword(passwordField)
                passwordField = ""
                if (store.couchConfigured()) app.settings.load()
            }) { Text("Save connection") }

            // Test connection: the values as typed (a just-typed password
            // that has not saved yet still counts), raw result shown.
            var testResult by remember { mutableStateOf<String?>(null) }
            var testing by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            TextButton(onClick = {
                if (testing) return@TextButton
                testing = true
                testResult = null
                scope.launch {
                    testResult = probeCouch(
                        urlField,
                        prefixField + "app-settings",
                        userField,
                        passwordField.ifEmpty { store.couchPassword.value },
                    )
                    testing = false
                }
            }) { Text(if (testing) "Testing..." else "Test connection") }
            testResult?.let {
                Text(
                    it.replace("\n", " | "),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (it.startsWith("OK")) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(20.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Local diagnostics", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Append app events and crash records to a file in the " +
                            "app's own storage. Nothing leaves the device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = diagnosticsOn,
                    onCheckedChange = { store.setDiagnosticsEnabled(it) },
                )
            }

            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(20.dp))

            Text(
                "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}
