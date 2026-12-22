package info.cemu.cemu.common.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.alpha

@Composable
fun Button(
    label: String,
    description: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    // CemuDS-gcc: the same frame as the other settings.
    run {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .settingFrame()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(8.dp)
                .alpha(if (enabled) 1f else 0.6f),
        ) {
            Text(
                modifier = Modifier.padding(vertical = 8.dp),
                text = label,
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
            if (description != null) {
                Text(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = LocalContentColor.current.copy(alpha = 0.7f),
                    text = description,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}
