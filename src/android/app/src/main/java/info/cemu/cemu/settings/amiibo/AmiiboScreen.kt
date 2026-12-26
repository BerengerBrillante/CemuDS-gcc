// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.settings.amiibo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import info.cemu.cemu.R
import info.cemu.cemu.common.ui.components.ScreenContent
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.emulation.PhysicalNfcTagReader
import info.cemu.cemu.emulation.importNfcTag
import info.cemu.cemu.emulation.listNfcTags
import info.cemu.cemu.emulation.savePhysicalNfcTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Emulated devices, Amiibo: the figures that can be scanned during a game (CemuDS-gcc). */
@Composable
fun AmiiboScreen(navigateBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tags by remember { mutableStateOf<List<File>?>(null) }
    var toRename by remember { mutableStateOf<File?>(null) }
    var toDelete by remember { mutableStateOf<File?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { tags = listNfcTags() }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            val refused = uris.count { importNfcTag(context, it) == null }
            message = if (refused == 0) null else tr("Not a valid NFC file")
            tags = listNfcTags()
        }
    }
    PhysicalNfcTagReader { tag, data ->
        scope.launch {
            message = if (savePhysicalNfcTag(tag.id, data)) null else tr("Not a valid NFC file")
            tags = listNfcTags()
        }
    }

    ScreenContent(
        appBarText = tr("Amiibo and NFC figures"),
        appBarHint = tr("During a game: side menu, Amiibo."),
        navigateBack = navigateBack,
        actions = {
            TextButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) { Text(tr("Import")) }
        },
    ) {
        message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        val list = tags ?: return@ScreenContent
        if (list.isEmpty()) {
            Text(
                tr("No figure yet.") + " " + tr("Import their .bin files, or hold a real one to the NFC reader if this device has one."),
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        list.chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                pair.forEach { Figure(it, onRename = { toRename = it }, onDelete = { toDelete = it }) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }

    toRename?.let { tag ->
        var name by remember(tag) { mutableStateOf(tag.nameWithoutExtension) }
        val newFile = renamed(tag, name)
        AlertDialog(
            onDismissRequest = { toRename = null },
            title = { Text(tr("Rename")) },
            text = { OutlinedTextField(name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = newFile != null, onClick = {
                    toRename = null
                    scope.launch {
                        withContext(Dispatchers.IO) { if (newFile?.exists() == false) tag.renameTo(newFile) }
                        tags = listNfcTags()
                    }
                }) { Text(tr("Rename")) }
            },
            dismissButton = { TextButton(onClick = { toRename = null }) { Text(tr("Cancel")) } },
        )
    }

    toDelete?.let { tag ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(tag.nameWithoutExtension) },
            text = { Text(tr("Delete this figure? What games saved on it is deleted too.")) },
            confirmButton = {
                TextButton(onClick = {
                    toDelete = null
                    scope.launch {
                        withContext(Dispatchers.IO) { tag.delete() }
                        tags = listNfcTags()
                    }
                }) { Text(tr("Delete")) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(tr("Cancel")) } },
        )
    }
}

/** Null when [name] cannot be a file's name. */
internal fun renamed(tag: File, name: String): File? {
    val clean = name.trim()
    if (clean.isEmpty() || clean.startsWith(".") || clean.any { it in "/\\:*?\"<>|" || it.isISOControl() }) return null
    return File(tag.parentFile, if (tag.extension.isEmpty()) clean else "$clean.${tag.extension}")
}

@Composable
private fun RowScope.Figure(tag: File, onRename: () -> Unit, onDelete: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onRename).padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Text(
                tag.nameWithoutExtension,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDelete) {
                Icon(painterResource(R.drawable.ic_delete), contentDescription = tr("Delete"))
            }
        }
    }
}
