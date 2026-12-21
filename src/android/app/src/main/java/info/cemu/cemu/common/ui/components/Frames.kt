// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/** CemuDS-gcc: each setting (toggle, choice, slider) draws in its own frame, unless set to false. */
val LocalFramedSettings = compositionLocalOf { true }

/** Puts each setting of [content] in its own frame. */
@Composable
fun FramedSettings(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFramedSettings provides true, content = content)
}

/** The frame of one setting, when [LocalFramedSettings] asks for it. */
@Composable
fun Modifier.settingFrame(): Modifier =
    if (!LocalFramedSettings.current) this
    else this
        .padding(horizontal = 4.dp, vertical = 4.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)

/** A frame around a group of settings (Audio: TV, GamePad). */
@Composable
fun SettingsGroupFrame(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .padding(6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(6.dp),
        content = content,
    )
}

/** Two columns of settings, side by side. */
@Composable
fun SettingsColumns(
    left: @Composable ColumnScope.() -> Unit,
    right: @Composable ColumnScope.() -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(modifier = Modifier.weight(1f), content = left)
        Column(modifier = Modifier.weight(1f), content = right)
    }
}

/** [items] in rows of [columns], the same width each. */
@Composable
fun <T> GridRows(items: List<T>, columns: Int, item: @Composable RowScope.(T) -> Unit) {
    items.chunked(columns).forEach { row ->
        Row(modifier = Modifier.fillMaxWidth()) {
            row.forEach { item(it) }
            repeat(columns - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
        }
    }
}
