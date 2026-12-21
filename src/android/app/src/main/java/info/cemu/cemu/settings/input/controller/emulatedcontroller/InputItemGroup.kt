package info.cemu.cemu.settings.input.controller.emulatedcontroller

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import info.cemu.cemu.common.ui.components.Header
import info.cemu.cemu.common.ui.components.settingFrame

@Composable
fun InputItemsGroup(
    groupName: String,
    inputIds: List<Int>,
    inputIdToString: (Int) -> String,
    onInputClick: (String, Int) -> Unit,
    onInputLongClick: (Int) -> Unit,
    controlsMapping: Map<Int, String>,
) {
    Header(groupName)
    // CemuDS-gcc: three columns.
    info.cemu.cemu.common.ui.components.GridRows(items = inputIds, columns = 3) {
        val buttonName = inputIdToString(it)
        androidx.compose.foundation.layout.Box(modifier = Modifier.weight(1f)) {
            InputItem(
                buttonName = buttonName,
                mapping = controlsMapping[it],
                onClick = { onInputClick(buttonName, it) },
                onLongClick = { onInputLongClick(it) },
            )
        }
    }
}

@Composable
fun InputItem(
    buttonName: String,
    mapping: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingFrame()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = buttonName,
            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
        )
        Text(
            text = mapping ?: "",
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium
        )
    }
}