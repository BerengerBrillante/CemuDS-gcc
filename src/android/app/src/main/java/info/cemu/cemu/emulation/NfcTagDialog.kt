package info.cemu.cemu.emulation

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.NfcA
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import info.cemu.cemu.common.ui.components.ScrollableDialog
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.nativeinterface.NativeActiveSettings
import info.cemu.cemu.nativeinterface.NativeEmulation
import info.cemu.cemu.nativeinterface.NativeEmulation.NfcTouchTagError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val NTAG215_SIZE = 540
private const val MAX_TAG_FILE_SIZE = 4096L
private const val NTAG_READ: Byte = 0x30
private const val NTAG_READ_SIZE = 16
private const val NTAG_PAGE_SIZE = 4

private fun nfcTagsFolder() = File(NativeActiveSettings.getUserDataPath(), "nfc")

/** The figures of this console. Games also save on them. */
suspend fun listNfcTags(): List<File> = withContext(Dispatchers.IO) {
    nfcTagsFolder().listFiles { file -> file.isFile }?.sortedBy { it.name.lowercase() } ?: emptyList()
}

@Composable
fun NfcTagDialog(
    onTagSelected: (File) -> Unit,
    onImport: (Uri) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val nfcAdapter = remember(context) { NfcAdapter.getDefaultAdapter(context) }
    val tags by produceState(emptyList<File>()) {
        value = listNfcTags()
    }
    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            onImport(uri)
            onDismiss()
        }

    ScrollableDialog(
        title = tr("Scan an amiibo"),
        onDismissRequest = onDismiss,
        buttons = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                    .align(Alignment.End),
            ) {
                TextButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) { Text(tr("Import")) }
                TextButton(onClick = onDismiss) { Text(tr("Cancel")) }
            }
        },
    ) {
        if (nfcAdapter != null) {
            Text(
                text = if (nfcAdapter.isEnabled) tr("Hold a physical amiibo to the device's NFC reader to scan it.")
                else tr("Turn on NFC to scan physical amiibo."),
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontStyle = FontStyle.Italic,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        if (tags.isEmpty()) {
            Text(
                text = tr("No figure yet."),
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontStyle = FontStyle.Italic,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        tags.forEach { tag ->
            Text(
                text = tag.nameWithoutExtension,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onTagSelected(tag)
                        onDismiss()
                    }
                    .padding(horizontal = 8.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
fun PhysicalNfcTagReader(onTagRead: (Tag, ByteArray) -> Unit) {
    val activity = LocalContext.current as? Activity ?: return
    val nfcAdapter = remember(activity) { NfcAdapter.getDefaultAdapter(activity) } ?: return
    val currentOnTagRead by rememberUpdatedState(onTagRead)
    DisposableEffect(activity, nfcAdapter) {
        nfcAdapter.enableReaderMode(
            activity,
            { tag -> readNtag215(tag)?.let { currentOnTagRead(tag, it) } },
            NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
            null,
        )
        onDispose { nfcAdapter.disableReaderMode(activity) }
    }
}

private fun readNtag215(tag: Tag): ByteArray? = runCatching {
    NfcA.get(tag).use { nfcA ->
        nfcA.connect()
        val data = ByteArray(NTAG215_SIZE)
        for (offset in 0 until NTAG215_SIZE step NTAG_READ_SIZE) {
            val page = (offset / NTAG_PAGE_SIZE).toByte()
            val pages = nfcA.transceive(byteArrayOf(NTAG_READ, page))
            require(pages.size >= NTAG_READ_SIZE)
            pages.copyInto(data, offset, 0, minOf(NTAG_READ_SIZE, NTAG215_SIZE - offset))
        }
        data
    }
}.getOrNull()

suspend fun touchNfcTag(tag: File): Int = withContext(Dispatchers.IO) {
    NativeEmulation.touchNfcTagFromFile(tag.absolutePath)
}

suspend fun importAndTouchNfcTag(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
    val tag = runCatching { copyToNfcTagsFolder(context, uri) }.getOrNull()
        ?: return@withContext NfcTouchTagError.NO_ACCESS
    val error = NativeEmulation.touchNfcTagFromFile(tag.absolutePath)
    if (error == NfcTouchTagError.INVALID_FILE_FORMAT) {
        tag.delete()
    }
    error
}

/** Kept without a game. Null if it is not an amiibo's file, or cannot be read. */
suspend fun importNfcTag(context: Context, uri: Uri): File? = withContext(Dispatchers.IO) {
    val tag = runCatching { copyToNfcTagsFolder(context, uri) }.getOrNull() ?: return@withContext null
    if (isAmiibo(tag)) return@withContext tag
    tag.delete()
    null
}

/** A real figure read by the device. One already here is left as it is: games saved on it. */
suspend fun savePhysicalNfcTag(tagId: ByteArray, data: ByteArray): Boolean = withContext(Dispatchers.IO) {
    if (!isAmiibo(data)) return@withContext false
    runCatching {
        val tag = physicalTagFile(tagId)
        if (!tag.exists()) {
            nfcTagsFolder().mkdirs()
            tag.writeBytes(data)
        }
    }.isSuccess
}

private fun isAmiibo(file: File) = file.length() in NTAG215_SIZE.toLong()..MAX_TAG_FILE_SIZE && isAmiibo(file.readBytes())

/** As the engine checks it (nn_nfp): the size and the lock bytes of an amiibo's NTAG215. */
internal fun isAmiibo(data: ByteArray) =
    data.size >= NTAG215_SIZE && data[10] == 0x0F.toByte() && data[11] == 0xE0.toByte()

private fun physicalTagFile(tagId: ByteArray) =
    File(nfcTagsFolder(), tagId.joinToString("", "amiibo-", ".bin") { "%02X".format(it) })

suspend fun touchPhysicalNfcTag(tagId: ByteArray, data: ByteArray): Int = withContext(Dispatchers.IO) {
    val tag = physicalTagFile(tagId)
    val isNewTag = !tag.exists()
    if (isNewTag && runCatching { nfcTagsFolder().mkdirs(); tag.writeBytes(data) }.isFailure) {
        return@withContext NfcTouchTagError.NO_ACCESS
    }
    val error = NativeEmulation.touchNfcTagFromFile(tag.absolutePath)
    if (isNewTag && error == NfcTouchTagError.INVALID_FILE_FORMAT) {
        tag.delete()
    }
    error
}

fun nfcTouchTagErrorMessage(error: Int): String? = when (error) {
    NfcTouchTagError.NO_ACCESS -> tr("Cannot open file")
    NfcTouchTagError.INVALID_FILE_FORMAT -> tr("Not a valid NFC file")
    else -> null
}

private fun copyToNfcTagsFolder(context: Context, uri: Uri): File {
    val name = context.contentResolver.query(
        uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
    )?.use { if (it.moveToFirst()) it.getString(0) else null }
        // Given by another app: never a path.
        ?.let { File(it).name }?.takeUnless { it.isBlank() || it == ".." || it == "." } ?: "amiibo.bin"
    val folder = nfcTagsFolder().apply { mkdirs() }
    val baseName = name.substringBeforeLast('.')
    val extension = name.substring(baseName.length)
    var tag = File(folder, name)
    var copyIndex = 1
    while (tag.exists()) {
        tag = File(folder, "$baseName ($copyIndex)$extension")
        copyIndex++
    }
    context.contentResolver.openInputStream(uri)!!.use { input ->
        tag.outputStream().use { input.copyTo(it) }
    }
    return tag
}
