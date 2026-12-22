package info.cemu.cemu.settings.storage

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import info.cemu.cemu.common.ui.components.settingFrame
import androidx.lifecycle.viewmodel.compose.viewModel
import info.cemu.cemu.common.ui.components.Button
import info.cemu.cemu.common.ui.components.ScreenContent
import info.cemu.cemu.common.ui.localization.tr

@Composable
fun DataStorageSettingsScreen(
    navigateBack: () -> Unit,
    viewModel: DataStorageSettingsViewModel = viewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    var showDefaultConfirmation by remember { mutableStateOf(false) }
    var showImportManualConfirmation by remember { mutableStateOf(false) }
    val isBlocked = uiState.isWorking || uiState.isEmulationRunning
    val hasCustomRoot = uiState.customRootUri != null

    val customRootLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                viewModel.chooseCustomRoot(uri.toString())
            } catch (_: SecurityException) {
                viewModel.reportError("Unable to keep SAF permission for the selected custom root.")
            }
        }

    // CemuDS-gcc: Gaming Control Center's vault; the picker opens on it.
    val gccLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                viewModel.chooseGccSaves(uri.toString())
            } catch (_: SecurityException) {
                viewModel.reportError("Unable to keep access to the Gaming Control Center folder.")
            }
        }
    val gccInitialUri = remember {
        android.provider.DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:GamingControlCenter/SAVEs",
        )
    }

    ScreenContent(
        appBarText = tr("Data storage"),
        navigateBack = navigateBack,
    ) {
      // CemuDS-gcc: two columns, each in its own colour: the status on the left, the
      // actions on the right; every status in its own frame.
      Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
       Column(
           modifier = Modifier
               .weight(1f)
               .padding(4.dp)
               .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
               .padding(4.dp),
       ) {
        // Only what is useful: where the data is, and when it was last synced.
        InfoLabel(
            label = tr("Location of the data"),
            value = uiState.customRootUri?.let(::folderName) ?: tr("Default app storage"),
        )
        if (hasCustomRoot) {
            InfoLabel(label = tr("Last save sync"), value = tr(uiState.lastSaveSync))
        }
        if (uiState.gccSavesUri != null) {
            InfoLabel(label = tr("Last copy to Gaming Control Center"), value = tr(uiState.lastGccSync))
        }
        if (hasCustomRoot && uiState.lastManualSync != DataStorageSettingsViewModel.NEVER) {
            InfoLabel(label = tr("Last manual import or export"), value = uiState.lastManualSync)
        }

        if (uiState.restartRequiredForStorage) {
            Notice(tr("Restart Cemu to activate the configured storage location."))
        }

        if (uiState.isSaveMirrorDirty) {
            Notice(tr("Unsynced save changes"))
        }

        if (uiState.isEmulationRunning) {
            Notice(tr("Close emulation before changing data storage or importing manual data."))
        }

        if (uiState.isWorking) {
            uiState.workingMessage?.let {
                Text(text = tr(it), modifier = Modifier.padding(8.dp))
            }
            LinearProgressIndicator(modifier = Modifier.padding(8.dp))
        }

        uiState.message?.let { Notice(tr(it)) }

        uiState.error?.let { Notice(tr(it), isError = true) }

       }
       Column(
           modifier = Modifier
               .weight(1f)
               .padding(4.dp)
               .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
               .padding(4.dp),
       ) {
        Button(
            label = tr("Choose custom root"),
            description = tr("Choose a folder for portable Cemu data. Game saves sync automatically; other data syncs manually."),
            enabled = !isBlocked,
            onClick = {
                customRootLauncher.launch(null)
            },
        )

        // CemuDS-gcc: our own option, next to the free one.
        Button(
            label = tr("Export saves to Gaming Control Center automatically"),
            description = if (uiState.gccSavesUri == null) {
                tr("Keep the game saves in GamingControlCenter/SAVEs/wiiu/cemuds, where Gaming Control Center finds them. Choose the SAVEs folder.")
            } else {
                tr("Saves are copied to GamingControlCenter/SAVEs/wiiu/cemuds after each game, keeping the most recent file. Tap to copy them now.")
            },
            enabled = !uiState.isWorking,
            onClick = {
                if (uiState.gccSavesUri == null) gccLauncher.launch(gccInitialUri) else viewModel.syncGccNow()
            },
        )
        if (uiState.gccSavesUri != null) {
            Button(
                label = tr("Import saves from Gaming Control Center now"),
                description = tr("Bring back the saves kept in Gaming Control Center. For each file, the most recent one is kept."),
                enabled = !isBlocked,
                onClick = { viewModel.importFromGccNow() },
            )
            Button(
                label = tr("Stop using Gaming Control Center"),
                description = tr("The saves already copied stay in Gaming Control Center."),
                enabled = !uiState.isWorking,
                onClick = { viewModel.chooseGccSaves(null) },
            )
        }

        if (hasCustomRoot) {
            Button(
                label = tr("Sync saves now"),
                description = tr("Copy the latest game saves to the custom folder."),
                enabled = !uiState.isWorking,
                onClick = {
                    viewModel.syncSavesNow()
                },
            )

            Button(
                label = tr("Import saves from custom root"),
                description = tr("Copy game saves from the custom folder into Cemu."),
                enabled = !isBlocked,
                onClick = {
                    viewModel.importSavesFromCustomRoot()
                },
            )

            Button(
                label = tr("Export manual data"),
                description = tr("Copy settings, controller profiles, and keys to the custom folder. Saves, games, updates, graphic packs, logs, and shader cache are not copied."),
                enabled = !isBlocked,
                onClick = {
                    viewModel.exportManualData()
                },
            )

            Button(
                label = tr("Import manual data"),
                description = tr("Copy settings, controller profiles, and keys from the custom folder. Saves, games, updates, graphic packs, logs, and shader cache are not copied."),
                enabled = !isBlocked,
                onClick = {
                    showImportManualConfirmation = true
                },
            )
        }

        if (hasCustomRoot) {
            Button(
                label = tr("Use default app storage"),
                description = tr("Migrate data back to default app-specific storage. Restart Cemu after migration."),
                enabled = !isBlocked,
                onClick = {
                    showDefaultConfirmation = true
                },
            )
        }

        uiState.pendingDeleteRootPath?.let { pendingDeletePath ->
            Button(
                label = tr("Delete previous data location"),
                description = pendingDeletePath,
                enabled = !isBlocked,
                onClick = {
                    showDeleteConfirmation = true
                },
            )
        }
       }
      }
    }

    if (showImportManualConfirmation) {
        AlertDialog(
            title = { Text(tr("Import manual data")) },
            text = {
                Text(
                    tr("This updates local settings, controller profiles, and keys from the custom folder. Saves, games, updates, graphic packs, logs, account data, and shader cache are not replaced by this action.")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showImportManualConfirmation = false
                        viewModel.importManualData()
                    },
                ) {
                    Text(tr("Import"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportManualConfirmation = false }) {
                    Text(tr("Cancel"))
                }
            },
            onDismissRequest = { showImportManualConfirmation = false },
        )
    }

    if (showDefaultConfirmation) {
        AlertDialog(
            title = { Text(tr("Use default app storage")) },
            text = {
                Text(
                    tr("Only do this when emulation is closed. Cemu will migrate current local data back to default app storage.")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDefaultConfirmation = false
                        viewModel.useDefaultAppStorage()
                    },
                ) {
                    Text(tr("Use default"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDefaultConfirmation = false }) {
                    Text(tr("Cancel"))
                }
            },
            onDismissRequest = { showDefaultConfirmation = false },
        )
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            title = { Text(tr("Delete previous data location")) },
            text = {
                Text(
                    tr("Only do this after restarting Cemu and confirming the new data location works.")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmation = false
                        viewModel.deletePendingRoot()
                    },
                ) {
                    Text(tr("Delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text(tr("Cancel"))
                }
            },
            onDismissRequest = { showDeleteConfirmation = false },
        )
    }
}

/** The folder of a "content://" address, as the user knows it: "SAVEs/wiiu/CemuDS". */
private fun folderName(uri: String): String = runCatching {
    android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(uri))
        .substringAfter(':').trim('/')
}.getOrNull()?.ifEmpty { null } ?: android.net.Uri.decode(uri).substringAfterLast(':')

@Composable
private fun InfoLabel(label: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingFrame()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = LocalContentColor.current.copy(alpha = 0.75f),
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun Notice(text: String, isError: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (isError) MaterialTheme.colorScheme.error else LocalContentColor.current,
        modifier = Modifier
            .fillMaxWidth()
            .settingFrame()
            .padding(12.dp),
    )
}
