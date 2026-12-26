package mihon.feature.engine

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import tachiyomi.i18n.MR
import java.util.Locale

@Composable
fun sourcePacksTab(): TabContent {
    return TabContent(
        titleRes = MR.strings.label_extensions,
        content = { contentPadding, _ ->
            SourcePacksContent(contentPadding = contentPadding)
        },
    )
}

@Composable
fun SourcePacksScreen() {
    val navigator = LocalNavigator.current
    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(R.string.source_packs_title),
                navigateUp = navigator::pop,
            )
        },
    ) { insets ->
        SourcePacksContent(contentPadding = insets)
    }
}

@Composable
private fun SourcePacksContent(contentPadding: PaddingValues) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val store = remember { context.appGraph.sourcePackStore }
    val packs by store.packsFlow.collectAsState()
    var showPasteDialog by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }

    fun handleImport(raw: String) {
        scope.launch {
            store.importJson(raw)
                .onSuccess { pack ->
                    context.toast(resources.getString(R.string.source_packs_imported, pack.name))
                }
                .onFailure { err ->
                    context.toast(
                        resources.getString(R.string.source_packs_invalid, err.message ?: "Error"),
                    )
                }
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                        val buffer = ByteArray(512 * 1024 + 1)
                        var size = 0
                        while (size < buffer.size) {
                            val count = input.read(buffer, size, buffer.size - size)
                            if (count < 0) break
                            size += count
                        }
                        require(size < buffer.size) { resources.getString(R.string.source_pack_size) }
                        buffer.decodeToString(endIndex = size)
                    }
                }
            }.onSuccess { handleImport(it) }
                .onFailure { err ->
                    context.toast(resources.getString(R.string.source_packs_invalid, err.message ?: "Read error"))
                }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.source_packs_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = { filePicker.launch(arrayOf("application/json", "*/*")) },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.source_packs_import_file))
            }
            OutlinedButton(
                onClick = { showPasteDialog = true },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.source_packs_paste))
            }
        }

        if (packs.isEmpty()) {
            Text(
                text = stringResource(R.string.source_packs_empty),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 24.dp),
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(packs, key = { it.id }) { pack ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${pack.name} (${pack.language.uppercase(Locale.ROOT)})",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = pack.baseUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        if (store.removePack(pack.id)) {
                                            context.toast(
                                                resources.getString(R.string.source_packs_removed, pack.name),
                                            )
                                        }
                                    }
                                },
                            ) {
                                Text(stringResource(R.string.source_packs_remove))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPasteDialog) {
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            title = { Text(stringResource(R.string.source_packs_paste)) },
            text = {
                OutlinedTextField(
                    value = pasteText,
                    onValueChange = { pasteText = it },
                    placeholder = { Text(stringResource(R.string.source_packs_paste_hint)) },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val content = pasteText.trim()
                        if (content.isNotEmpty()) {
                            handleImport(content)
                            pasteText = ""
                        }
                        showPasteDialog = false
                    },
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPasteDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}
