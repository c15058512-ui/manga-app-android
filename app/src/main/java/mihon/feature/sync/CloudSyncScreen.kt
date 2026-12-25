package mihon.feature.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.SupportUsRoute
import java.text.DateFormat
import java.util.Date

@Composable
fun CloudSyncScreen() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.appGraph.syncPreferences }
    val manager = remember { context.appGraph.cloudSyncManager }

    var serverUrl by remember { mutableStateOf(prefs.serverUrl.get()) }
    var token by remember { mutableStateOf(prefs.bearerToken.get()) }
    var passphrase by remember { mutableStateOf(prefs.passphrase.get()) }
    var autoSync by remember { mutableStateOf(prefs.autoSyncEnabled.get()) }
    var lastSyncTime by remember { mutableStateOf(prefs.lastSyncTime.get()) }
    var lastSyncVersion by remember { mutableStateOf(prefs.lastSyncVersion.get()) }
    var syncing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(R.string.cloud_sync_title),
                navigateUp = navigator::pop,
            )
        },
    ) { insets ->
        Column(
            modifier = Modifier
                .padding(insets)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.cloud_sync_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!manager.isEligible) {
                Text(
                    text = stringResource(R.string.cloud_sync_pro_required),
                    style = MaterialTheme.typography.titleMedium,
                )
                Button(
                    onClick = { navigator.push(SupportUsRoute) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.cloud_sync_open_pro))
                }
            } else {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = {
                        serverUrl = it
                        prefs.serverUrl.set(it.trim())
                    },
                    label = { Text(stringResource(R.string.cloud_sync_server_url)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = {
                        token = it
                        prefs.bearerToken.set(it.trim())
                    },
                    label = { Text(stringResource(R.string.cloud_sync_token)) },
                    placeholder = { Text(stringResource(R.string.cloud_sync_token_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        prefs.passphrase.set(it)
                    },
                    label = { Text(stringResource(R.string.cloud_sync_passphrase)) },
                    placeholder = { Text(stringResource(R.string.cloud_sync_passphrase_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.cloud_sync_auto),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = autoSync,
                        onCheckedChange = { enabled ->
                            autoSync = enabled
                            prefs.autoSyncEnabled.set(enabled)
                            CloudSyncWorker.setupTask(context, enabled)
                        },
                    )
                }

                if (syncing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }

                val lastLabel = if (lastSyncTime > 0L) {
                    val formatted = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                        .format(Date(lastSyncTime))
                    stringResource(R.string.cloud_sync_last, formatted, lastSyncVersion)
                } else {
                    stringResource(R.string.cloud_sync_never)
                }
                Text(text = lastLabel, style = MaterialTheme.typography.bodySmall)
                statusMessage?.let { Text(text = it, style = MaterialTheme.typography.bodySmall) }

                Button(
                    onClick = {
                        if (token.isBlank()) {
                            statusMessage = context.getString(R.string.cloud_sync_missing_token)
                            return@Button
                        }
                        scope.launch {
                            syncing = true
                            val result = manager.syncNow()
                            syncing = false
                            if (result.ok) {
                                lastSyncTime = prefs.lastSyncTime.get()
                                lastSyncVersion = result.version
                                statusMessage = context.getString(R.string.cloud_sync_ok, result.version)
                            } else {
                                statusMessage = context.getString(
                                    R.string.cloud_sync_failed,
                                    result.message ?: "Error",
                                )
                            }
                        }
                    },
                    enabled = !syncing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.cloud_sync_now))
                }

                OutlinedButton(
                    onClick = { confirmDelete = true },
                    enabled = !syncing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.cloud_sync_delete))
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.cloud_sync_delete_confirm_title)) },
            text = { Text(stringResource(R.string.cloud_sync_delete_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        scope.launch {
                            syncing = true
                            manager.deleteCloudAccount()
                                .onSuccess {
                                    token = ""
                                    autoSync = false
                                    lastSyncTime = 0L
                                    lastSyncVersion = 0
                                    CloudSyncWorker.setupTask(context, false)
                                    context.toast(context.getString(R.string.cloud_sync_deleted))
                                }
                                .onFailure { err ->
                                    context.toast(
                                        context.getString(R.string.cloud_sync_failed, err.message ?: "Error"),
                                    )
                                }
                            syncing = false
                        }
                    },
                ) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}
