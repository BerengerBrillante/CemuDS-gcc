// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import info.cemu.cemu.common.ui.components.Toggle
import info.cemu.cemu.common.ui.localization.tr

/**
 * Shown under "GamePad position" when "Stream out" is chosen: how the other device connects.
 * The user's own controllers are not touched (see StreamPads).
 */
@Composable
fun StreamOutSettings() {
    var isWithoutCode by rememberSaveable { mutableStateOf(GamePadStreamSettings.isWithoutCode()) }
    var code by rememberSaveable { mutableStateOf(GamePadStreamSettings.code()) }

    Column(modifier = Modifier.padding(start = 16.dp)) {
        Text(
            text = tr("Set up your controllers as you like: streaming does not change them. The other device becomes the Wii U GamePad. If one of your controllers is already a GamePad, both share it."),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(8.dp),
        )
        Text(
            text = tr("On the other device: CemuDS-gcc, GamePad icon at the top of the game list."),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(8.dp),
        )
        if (!isWithoutCode) {
            Row(
                modifier = Modifier.padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Pairing code: {0}", code.toString()), style = MaterialTheme.typography.titleMedium)
                Button(onClick = { code = GamePadStreamSettings.newCode() }) {
                    Text(tr("New code"))
                }
            }
        }
        Toggle(
            label = tr("Without pairing code"),
            description = tr("Anybody on this network can then watch the screen and touch it."),
            checked = isWithoutCode,
            onCheckedChanged = {
                isWithoutCode = it
                GamePadStreamSettings.setWithoutCode(it)
            },
        )
        PlayWithoutWifiSection()
    }
}

/**
 * On the game screen, while no device shows the GamePad yet: what to type on the other device,
 * so nobody has to leave the game to find the code.
 */
@Composable
fun StreamOutWaitingBanner(modifier: Modifier) {
    val network by WifiDirect.network.collectAsState()
    val text = buildString {
        append(tr("GamePad: waiting for the other device"))
        if (GamePadStreamSettings.isWithoutCode()) append(" · " + tr("without code"))
        else append(" · " + tr("code {0}", GamePadStreamSettings.code().toString()))
        network?.let { append(" · " + tr("network {0}", it.name)) }
    }
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier
            .padding(8.dp)
            .background(Color(0xAA000000), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}
