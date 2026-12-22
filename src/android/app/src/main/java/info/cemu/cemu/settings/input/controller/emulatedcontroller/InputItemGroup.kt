package info.cemu.cemu.settings.input.controller.emulatedcontroller

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import info.cemu.cemu.common.ui.components.Header
import info.cemu.cemu.common.ui.components.settingFrame

/** CemuDS-gcc: a control shown on the line of the "Buttons" title (Setup all inputs). */
val LocalFirstGroupAction = androidx.compose.runtime.compositionLocalOf<(@Composable () -> Unit)?> { null }

@Composable
fun InputItemsGroup(
    groupName: String,
    inputIds: List<Int>,
    inputIdToString: (Int) -> String,
    onInputClick: (String, Int) -> Unit,
    onInputLongClick: (Int) -> Unit,
    controlsMapping: Map<Int, String>,
) {
    val action = LocalFirstGroupAction.current
    if (action != null && groupName == info.cemu.cemu.common.ui.localization.tr("Buttons")) {
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Header(groupName, modifier = Modifier.weight(1f))
            action()
        }
    } else {
        Header(groupName)
    }
    // CemuDS-gcc: directions laid out like a keyboard's arrows:
    //   (click)  up    -
    //   left     down  right
    val arrows = listOf("up", "down", "left", "right").map { info.cemu.cemu.common.ui.localization.tr(it) }
    if (inputIds.size in 4..5 && inputIds.takeLast(4).map(inputIdToString) == arrows) {
        val (up, down, left, right) = inputIds.takeLast(4)
        val click = if (inputIds.size == 5) inputIds.first() else null
        @Composable
        fun Cell(id: Int?, highlighted: Boolean = false, modifier: Modifier) {
            androidx.compose.foundation.layout.Box(modifier = modifier) {
                if (id != null) {
                    val buttonName = inputIdToString(id)
                    InputItem(
                        buttonName = buttonName,
                        mapping = controlsMapping[id],
                        onClick = { onInputClick(buttonName, id) },
                        onLongClick = { onInputLongClick(id) },
                        highlighted = highlighted,
                    )
                }
            }
        }
        androidx.compose.foundation.layout.Row(modifier = Modifier.fillMaxWidth()) {
            Cell(click, highlighted = true, modifier = Modifier.weight(1f))
            Cell(up, modifier = Modifier.weight(1f))
            Cell(null, modifier = Modifier.weight(1f))
        }
        androidx.compose.foundation.layout.Row(modifier = Modifier.fillMaxWidth()) {
            Cell(left, modifier = Modifier.weight(1f))
            Cell(down, modifier = Modifier.weight(1f))
            Cell(right, modifier = Modifier.weight(1f))
        }
        return
    }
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
    highlighted: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingFrame()
            .then(
                // CemuDS-gcc: the stick click in another colour than the directions.
                if (highlighted) Modifier.background(
                    androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer,
                    androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                ) else Modifier
            )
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
            text = mapping?.ifEmpty { null } ?: info.cemu.cemu.common.ui.localization.tr("Not assigned"),
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            modifier = if (mapping.isNullOrEmpty()) Modifier.alpha(0.5f) else Modifier,
        )
    }
}