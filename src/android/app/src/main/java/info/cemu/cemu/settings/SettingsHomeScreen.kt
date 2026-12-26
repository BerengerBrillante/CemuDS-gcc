// SPDX-License-Identifier: MPL-2.0
// CemuDS-gcc: one full page, like Eden's, instead of the small menu of the game list.

package info.cemu.cemu.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
    val goToGamePad: () -> Unit = {},
    val goToAmiibo: () -> Unit = {},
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
        TwoColumns(
            { Entry(R.drawable.ic_settings, tr("Advanced settings"), tr("Wii U, graphics, audio, overlay, account"), actions.goToAdvanced, modifier = it) },
            { Entry(R.drawable.ic_box, tr("Emulated devices"), tr("Wii U GamePad, Skylander Portal, Infinity Base, Dimensions Toypad…"), actions.goToDevices, modifier = it) },
            { Entry(R.drawable.ic_controller, tr("Controls"), tr("Players 1 to 8 (with motion and vibration), Gaming Control Center controllers"), actions.goToControls, modifier = it) },
            {
                Entry(
                    R.drawable.ic_build, tr("GPU driver manager"),
                    if (gccDrivers) tr("Install other GPU drivers, straight from Gaming Control Center's DRIVERs folder")
                    else tr("Install other GPU drivers"),
                    actions.goToCustomDrivers, extra = driver, modifier = it,
                )
            },
            { Entry(R.drawable.ic_package_2, tr("Graphic packs"), tr("Resolution, FPS and other game patches"), actions.goToGraphicPacks, modifier = it) },
            { Entry(R.drawable.ic_lists, tr("Title manager"), tr("Installed games, updates, DLC and saves"), actions.goToTitleManager, modifier = it) },
            {
                Entry(R.drawable.ic_download, tr("Share log file"), tr("Share Cemu's log to debug issues"), onClick = {
                    if (!logFileExists()) message = tr("Log file doesn't exist")
                    else if (!tryShareLogFile(context)) message = tr("Failed to open log file")
                }, modifier = it)
            },
            {
                Entry(R.drawable.ic_box, tr("Open Cemu folder"), tr("Cemu's files in the file manager"), onClick = {
                    if (!tryOpenCemuFolder(context)) message = tr("Failed to open Cemu folder")
                }, modifier = it)
            },
        )
        // About stays on the whole width.
        Entry(R.drawable.ic_question_mark, tr("About Cemu"), tr("Version, credits and licences"), actions.goToAboutCemu, modifier = Modifier.padding(horizontal = 4.dp))
        message?.let { Text(it, modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
fun AdvancedSettingsScreen(actions: SettingsHomeActions, navigateBack: () -> Unit) {
    ScreenContent(appBarText = tr("Advanced settings"), navigateBack = navigateBack) {
        TwoColumns(
            { Entry(R.drawable.ic_settings, tr("Wii U settings"), tr("Game paths, language, console language"), actions.goToGeneralSettings, modifier = it) },
            { Entry(R.drawable.ic_package_2, tr("Graphics settings"), tr("Graphic API, resolution, upscaling, VSync"), actions.goToGraphicsSettings, modifier = it) },
            { Entry(R.drawable.ic_box, tr("Audio settings"), tr("TV and GamePad: volume, channels, latency"), actions.goToAudioSettings, modifier = it) },
            { Entry(R.drawable.ic_lists, tr("Overlay settings"), tr("FPS, CPU and GPU information on screen"), actions.goToOverlaySettings, modifier = it) },
        )
        // Account settings on the whole width.
        Entry(R.drawable.ic_check_circle, tr("Account settings"), tr("Online accounts"), actions.goToAccountSettings, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
fun EmulatedDevicesScreen(actions: SettingsHomeActions, navigateBack: () -> Unit) {
    ScreenContent(appBarText = tr("Emulated devices"), navigateBack = navigateBack) {
        TwoColumns(
            { Entry(R.drawable.ic_controller, tr("Wii U GamePad"), tr("Its screen next to the TV, or streamed to another device"), actions.goToGamePad, modifier = it) },
            { DeviceToggle(tr("Skylander Portal"), NativeSettings::isEmulateSkylanderPortalEnabled, NativeSettings::setEmulateSkylanderPortalEnabled, it) },
            { DeviceToggle(tr("Infinity Base"), NativeSettings::isEmulateInfinityBaseEnabled, NativeSettings::setEmulateInfinityBaseEnabled, it) },
            { DeviceToggle(tr("Dimensions Toypad"), NativeSettings::isEmulateDimensionsToypadEnabled, NativeSettings::setEmulateDimensionsToypadEnabled, it) },
            { Entry(R.drawable.ic_box, tr("Balance Board"), tr("Not available yet in Cemu for Android"), onClick = null, modifier = it) },
            { Entry(R.drawable.ic_box, tr("Amiibo and NFC figures"), tr("Import and sort them, to scan them during a game"), actions.goToAmiibo, modifier = it) },
        )
        Entry(R.drawable.ic_box, tr("Dolphin Bar"), tr("Not available yet in Cemu for Android"), onClick = null, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
fun ControlsScreen(
    goToControllerSettings: (Int) -> Unit,
    /** Null during a game: only the players are shown then. */
    goToInputSettings: (() -> Unit)?,
    navigateBack: () -> Unit,
) {
    remember {
        info.cemu.cemu.common.input.PlayerProfiles.update(info.cemu.cemu.common.android.inputdevice.listGameControllers())
        GccVirtualPads.applyDefaults()
    }
    var gcc by remember { mutableStateOf(GccVirtualPads.isEnabled()) }
    val players: Array<@Composable (Modifier) -> Unit> = Array(NativeInput.MAX_CONTROLLERS) { index ->
        { m: Modifier ->
            val type = if (NativeInput.isControllerDisabled(index)) NativeInput.EmulatedControllerType.DISABLED
            else NativeInput.getControllerType(index)
            Entry(R.drawable.ic_controller, tr("Player {0}", (index + 1).toString()), controllerTypeToString(type), onClick = {
                goToControllerSettings(index)
            }, modifier = m)
        }
    }
    ScreenContent(
        appBarText = tr("Controls"),
        appBarHint = tr("Wii U GamePad first (2 at most), Pro and Classic last."),
        navigateBack = navigateBack,
    ) {
        TwoColumns(*players)
        if (goToInputSettings != null) TwoColumns(
            {
                SwitchEntry(
                    R.drawable.ic_controller,
                    tr("Gaming Control Center controllers"),
                    tr("Virtual-P1 to Virtual-P8 always go to players 1 to 8."),
                    gcc,
                    it,
                ) { value ->
                    gcc = value
                    GccVirtualPads.setEnabled(value)
                }
            },
            { Entry(R.drawable.ic_settings, tr("Other input settings"), tr("Hotkeys, on-screen controls"), goToInputSettings, modifier = it) },
        )
    }
}

@Composable
private fun Entry(icon: Int, title: String, description: String, onClick: (() -> Unit)?, extra: String? = null, modifier: Modifier = Modifier) {
    val click = onClick?.let { dropUnlessResumed(block = it) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .alpha(if (onClick == null) 0.5f else 1f),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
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
private fun SwitchEntry(icon: Int, title: String, description: String, checked: Boolean, modifier: Modifier = Modifier, onChanged: (Boolean) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize().clickable { onChanged(!checked) }.padding(16.dp),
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
private fun DeviceToggle(title: String, get: () -> Boolean, set: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    var checked by remember { mutableStateOf(get()) }
    SwitchEntry(R.drawable.ic_box, title, tr("Emulated USB device"), checked, modifier) {
        checked = it
        set(it)
    }
}


/** Entries two by two, the same height on a row (CemuDS-gcc settings menus). */
@Composable
private fun TwoColumns(vararg items: @Composable (Modifier) -> Unit) {
    items.toList().chunked(2).forEach { pair ->
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 4.dp)) {
            pair.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}
