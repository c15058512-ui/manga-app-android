package mihon.feature.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.SupportUsRoute
import mihon.feature.membership.Membership
import java.text.DateFormat
import java.util.Date

@Composable
fun CloudSyncScreen() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.appGraph.syncPreferences }
    val manager = remember { context.appGraph.cloudSyncManager }

    var serverUrl by remember { mutableStateOf(prefs.serverUrl.get()) }
    val uriHandler = LocalUriHandler.current
    val membership by Membership.state.collectAsStateWithLifecycle()
    val eligible = membership.member == true || BuildConfig.DEBUG
    val token = remember { TextFieldState() }
    val passphrase = remember { TextFieldState() }
    var savedPassphrase by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var expiry by remember { mutableLongStateOf(0L) }
    var signedIn by remember { mutableStateOf(false) }
    val identity = remember { TextFieldState() }
    var advanced by remember { mutableStateOf(false) }
    var autoSync by remember { mutableStateOf(prefs.autoSyncEnabled.get()) }
    var lastSyncTime by remember { mutableLongStateOf(prefs.lastSyncTime.get()) }
    var lastSyncVersion by remember { mutableIntStateOf(prefs.lastSyncVersion.get()) }
    var syncing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    suspend fun refreshAccount() {
        val session = withContext(Dispatchers.IO) {
            val store = manager.secrets
            Triple(store.accountUserId, store.sessionExpiresAt, store.bearerToken.isNotBlank())
        }
        user = session.first
        expiry = session.second
        signedIn = session.third
        savedPassphrase = withContext(Dispatchers.IO) { manager.secrets.passphrase }
        passphrase.setTextAndPlaceCursorAtEnd(savedPassphrase)
        token.clearText()
        identity.clearText()
        autoSync = prefs.autoSyncEnabled.get()
        lastSyncTime = prefs.lastSyncTime.get()
        lastSyncVersion = prefs.lastSyncVersion.get()
    }

    LaunchedEffect(Unit) { refreshAccount() }

    fun perform(success: Int, action: suspend () -> Result<Unit>) {
        syncing = true
        scope.launch {
            val result = action()
            if (result.isSuccess) {
                refreshAccount()
                if (!autoSync) CloudSyncWorker.setupTask(context, false)
            }
            statusMessage = resources.getString(if (result.isSuccess) success else R.string.cloud_sync_action_failed)
            syncing = false
        }
    }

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

            Text(stringResource(R.string.cloud_sync_account), style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    !signedIn -> stringResource(R.string.cloud_sync_signed_out)
                    user.isBlank() -> stringResource(R.string.cloud_sync_manual_status)
                    else -> stringResource(R.string.cloud_sync_signed_in, user)
                },
            )
            if (expiry > 0) {
                val date = DateFormat.getDateTimeInstance().format(Date(expiry))
                val label = if (System.currentTimeMillis() >= expiry) {
                    R.string.cloud_sync_expired
                } else {
                    R.string.cloud_sync_expiry
                }
                Text(stringResource(label, date))
            }
            OutlinedSecureTextField(
                state = identity,
                label = { Text(stringResource(R.string.cloud_sync_id_token)) },
                textObfuscationMode = TextObfuscationMode.Hidden,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = !syncing && identity.text.isNotBlank(),
                onClick = {
                    perform(R.string.cloud_sync_authenticated) {
                        manager.exchangeIdentityToken("google", identity.text.toString())
                    }
                },
            ) { Text(stringResource(R.string.cloud_sync_sign_in)) }
            OutlinedButton(
                enabled = !syncing && identity.text.isNotBlank(),
                onClick = {
                    perform(R.string.cloud_sync_authenticated) {
                        manager.exchangeIdentityToken("google", identity.text.toString(), "delete")
                    }
                },
            ) { Text(stringResource(R.string.cloud_sync_auth_delete)) }
            TextButton(onClick = { advanced = !advanced }) {
                Text(stringResource(R.string.cloud_sync_advanced))
            }
            if (advanced) {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text(stringResource(R.string.cloud_sync_server_url)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedSecureTextField(
                    state = token,
                    label = { Text(stringResource(R.string.cloud_sync_token)) },
                    placeholder = { Text(stringResource(R.string.cloud_sync_token_hint)) },
                    textObfuscationMode = TextObfuscationMode.Hidden,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    enabled = !syncing && token.text.isNotBlank(),
                    onClick = {
                        perform(R.string.cloud_sync_authenticated) {
                            manager.saveManualSession(serverUrl, token.text.toString())
                        }
                    },
                ) { Text(stringResource(R.string.common_save)) }
            }

            OutlinedButton(onClick = { confirmDelete = true }, enabled = !syncing && signedIn) {
                Text(stringResource(R.string.cloud_sync_delete))
            }
            TextButton(
                onClick = { perform(R.string.cloud_sync_signed_out) { manager.signOutLocally() } },
                enabled = !syncing,
            ) { Text(stringResource(R.string.cloud_sync_sign_out)) }
            TextButton(onClick = { uriHandler.openUri(BuildConfig.DELETE_ACCOUNT_URL) }) {
                Text(stringResource(R.string.cloud_sync_web_delete))
            }
            statusMessage?.let { Text(text = it, style = MaterialTheme.typography.bodySmall) }
            if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth())

            if (!eligible) {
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
                OutlinedSecureTextField(
                    state = passphrase,
                    label = { Text(stringResource(R.string.cloud_sync_passphrase)) },
                    placeholder = { Text(stringResource(R.string.cloud_sync_passphrase_hint)) },
                    textObfuscationMode = TextObfuscationMode.Hidden,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (passphrase.text.toString() != savedPassphrase) {
                    OutlinedButton(
                        enabled = !syncing && signedIn,
                        onClick = {
                            perform(R.string.cloud_sync_saved) { manager.savePassphrase(passphrase.text.toString()) }
                        },
                    ) { Text(stringResource(R.string.common_save)) }
                }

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
                        enabled = signedIn && !syncing && passphrase.text.toString() == savedPassphrase,
                        onCheckedChange = { enabled ->
                            autoSync = enabled
                            prefs.autoSyncEnabled.set(enabled)
                            CloudSyncWorker.setupTask(context, enabled)
                        },
                    )
                }

                val lastLabel = if (lastSyncTime > 0L) {
                    val formatted = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                        .format(Date(lastSyncTime))
                    stringResource(R.string.cloud_sync_last, formatted, lastSyncVersion)
                } else {
                    stringResource(R.string.cloud_sync_never)
                }
                Text(text = lastLabel, style = MaterialTheme.typography.bodySmall)

                Button(
                    onClick = {
                        if (!signedIn) {
                            statusMessage = resources.getString(R.string.cloud_sync_missing_token)
                            return@Button
                        }
                        scope.launch {
                            syncing = true
                            val result = manager.syncNow()
                            syncing = false
                            if (result.ok) {
                                lastSyncTime = prefs.lastSyncTime.get()
                                lastSyncVersion = result.version
                                statusMessage = resources.getString(R.string.cloud_sync_ok, result.version)
                            } else {
                                statusMessage = resources.getString(
                                    R.string.cloud_sync_failed,
                                    result.message ?: resources.getString(R.string.cloud_sync_check_settings),
                                )
                            }
                        }
                    },
                    enabled = !syncing && passphrase.text.toString() == savedPassphrase,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.cloud_sync_now))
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
                        perform(R.string.cloud_sync_deleted) { manager.deleteCloudAccount() }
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
