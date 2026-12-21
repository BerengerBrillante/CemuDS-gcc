// SPDX-License-Identifier: MPL-2.0
// CemuDS-gcc: one full page, like Eden's, instead of the small menu of the game list.

package info.cemu.cemu.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import info.cemu.cemu.R
import info.cemu.cemu.common.customdrivers.GccDrivers
import info.cemu.cemu.common.customdrivers.parseInstalledDrivers
import info.cemu.cemu.common.input.GccVirtualPads
import info.cemu.cemu.common.ui.components.Header
import info.cemu.cemu.common.ui.components.ScreenContent
import info.cemu.cemu.common.ui.localization.controllerTypeToString
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.games.list.logFileExists
import info.cemu.cemu.games.list.tryOpenCemuFolder
import info.cemu.cemu.games.list.tryShareLogFile
import info.cemu.cemu.nativeinterface.NativeInput
import info.cemu.cemu.nativeinterface.NativeSettings

class SettingsHomeActions(
    val goToGeneralSettings: () -> Unit,
    val goToInputSettings: () -> Unit,
    val goToGraphicsSettings: () -> Unit,
    val goToAudioSettings: () -> Unit,
    val goToOverlaySettings: () -> Unit,
    val goToAccountSettings: () -> Unit,
    val goToControllerSettings: (Int) -> Unit,
    val goToCustomDrivers: () -> Unit,
    val goToGraphicPacks: () -> Unit,
    val goToTitleManager: () -> Unit,
    val goToAboutCemu: () -> Unit,
    val goToAdvanced: () -> Unit = {},
    val goToDevices: () -> Unit = {},
    val goToControls: () -> Unit = {},
)

@Composable
fun SettingsHomeScreen(actions: SettingsHomeActions, navigateBack: () -> Unit) {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    var driver by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val path = NativeSettings.getCustomDriverPath()
        driver = if (path == null) tr("System driver")
        else parseInstalledDrivers().firstOrNull { it.path == path }
            ?.let { "${it.metadata.name} ${it.metadata.driverVersion}" } ?: path.substringAfterLast('/')
    }
    val gccDrivers = remember { GccDrivers.isAvailable(context) }

    ScreenContent(appBarText = tr("Settings"), navigateBack = navigateBack) {
        Entry(R.drawable.ic_settings, tr("Advanced settings"), tr("General, graphics, audio, overlay, account"), actions.goToAdvanced)
        Entry(R.drawable.ic_box, tr("Emulated devices"), tr("Wii U GamePad, Skylander Portal, Infinity Base, Dimensions Toypad…"), actions.goToDevices)
        Entry(R.drawable.ic_controller, tr("Controls"), tr("Players 1 to 8, Gaming Control Center controllers"), actions.goToControls)
        Entry(
            R.drawable.ic_build, tr("GPU driver manager"),
            if (gccDrivers) tr("Install other GPU drivers, straight from Gaming Control Center's DRIVERs folder")
            else tr("Install other GPU drivers"),
            actions.goToCustomDrivers, extra = driver,
        )
        Entry(R.drawable.ic_package_2, tr("Graphic packs"), tr("Resolution, FPS and other game patches"), actions.goToGraphicPacks)
        Entry(R.drawable.ic_lists, tr("Title manager"), tr("Installed games, updates, DLC and saves"), actions.goToTitleManager)
        Entry(R.drawable.ic_download, tr("Share log file"), tr("Share Cemu's log to debug issues"), onClick = {
            if (!logFileExists()) message = tr("Log file doesn't exist")
            else if (!tryShareLogFile(context)) message = tr("Failed to open log file")
        })
        Entry(R.drawable.ic_box, tr("Open Cemu folder"), tr("Cemu's files in the file manager"), onClick = {
            if (!tryOpenCemuFolder(context)) message = tr("Failed to open Cemu folder")
        })
        Entry(R.drawable.ic_question_mark, tr("About Cemu"), tr("Version, credits and licences"), actions.goToAboutCemu)
        message?.let { Text(it, modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
fun AdvancedSettingsScreen(actions: SettingsHomeActions, navigateBack: () -> Unit) {
    ScreenContent(appBarText = tr("Advanced settings"), navigateBack = navigateBack) {
        Entry(R.drawable.ic_settings, tr("General settings"), tr("Game paths, language, GamePad position"), actions.goToGeneralSettings)
        Entry(R.drawable.ic_package_2, tr("Graphics settings"), tr("Graphic API, resolution, upscaling, VSync"), actions.goToGraphicsSettings)
        Entry(R.drawable.ic_box, tr("Audio settings"), tr("Volume, channels, latency"), actions.goToAudioSettings)
        Entry(R.drawable.ic_lists, tr("Overlay settings"), tr("FPS, CPU and GPU information on screen"), actions.goToOverlaySettings)
        Entry(R.drawable.ic_check_circle, tr("Account settings"), tr("Online accounts"), actions.goToAccountSettings)
    }
}

@Composable
fun EmulatedDevicesScreen(actions: SettingsHomeActions, navigateBack: () -> Unit) {
    ScreenContent(appBarText = tr("Emulated devices"), navigateBack = navigateBack) {
        Entry(R.drawable.ic_controller, tr("Wii U GamePad"), tr("Its screen next to the TV, or streamed to another device (General settings, GamePad position)"), actions.goToGeneralSettings)
        DeviceToggle(tr("Skylander Portal"), NativeSettings::isEmulateSkylanderPortalEnabled, NativeSettings::setEmulateSkylanderPortalEnabled)
        DeviceToggle(tr("Infinity Base"), NativeSettings::isEmulateInfinityBaseEnabled, NativeSettings::setEmulateInfinityBaseEnabled)
        DeviceToggle(tr("Dimensions Toypad"), NativeSettings::isEmulateDimensionsToypadEnabled, NativeSettings::setEmulateDimensionsToypadEnabled)
        Entry(R.drawable.ic_box, tr("Balance Board"), tr("Not available yet in Cemu for Android"), onClick = null)
        Entry(R.drawable.ic_box, tr("Dolphin Bar"), tr("Not available yet in Cemu for Android"), onClick = null)
    }
}

@Composable
fun ControlsScreen(actions: SettingsHomeActions, navigateBack: () -> Unit) {
    ScreenContent(appBarText = tr("Controls"), navigateBack = navigateBack) {
        for (index in 0 until NativeInput.MAX_CONTROLLERS) {
            val type = if (NativeInput.isControllerDisabled(index)) NativeInput.EmulatedControllerType.DISABLED
            else NativeInput.getControllerType(index)
            Entry(R.drawable.ic_controller, tr("Player {0}", (index + 1).toString()), controllerTypeToString(type), onClick = {
                actions.goToControllerSettings(index)
            })
        }
        var gcc by remember { mutableStateOf(GccVirtualPads.isEnabled()) }
        SwitchEntry(
            R.drawable.ic_controller,
            tr("Gaming Control Center controllers"),
            tr("Virtual-P1 to Virtual-P8 always go to players 1 to 8 (same as on Eden and Dolphin)."),
            gcc,
        ) {
            gcc = it
            GccVirtualPads.setEnabled(it)
        }
        Entry(R.drawable.ic_settings, tr("Other input settings"), tr("Hotkeys, on-screen controls, this device's motion and vibration"), actions.goToInputSettings)
    }
}

@Composable
private fun Entry(icon: Int, title: String, description: String, onClick: (() -> Unit)?, extra: String? = null) {
    val click = onClick?.let { dropUnlessResumed(block = it) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .alpha(if (onClick == null) 0.5f else 1f),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
                .padding(16.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(28.dp))
            Column(modifier = Modifier.padding(start = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(description, style = MaterialTheme.typography.bodySmall)
                extra?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}

@Composable
private fun SwitchEntry(icon: Int, title: String, description: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { onChanged(!checked) }.padding(16.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(28.dp))
            Column(modifier = Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(description, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = checked, onCheckedChange = onChanged)
        }
    }
}

@Composable
private fun DeviceToggle(title: String, get: () -> Boolean, set: (Boolean) -> Unit) {
    var checked by remember { mutableStateOf(get()) }
    SwitchEntry(R.drawable.ic_box, title, tr("Emulated USB device"), checked) {
        checked = it
        set(it)
    }
}

