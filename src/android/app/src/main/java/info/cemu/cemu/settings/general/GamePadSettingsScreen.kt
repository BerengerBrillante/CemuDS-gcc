// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.settings.general

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import info.cemu.cemu.common.settings.GamePadPosition
import info.cemu.cemu.common.ui.components.ScreenContent
import info.cemu.cemu.common.ui.components.SingleSelection
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.gccstream.StreamOutSettings

/** Emulated devices, Wii U GamePad: where its screen goes (CemuDS-gcc). */
@Composable
fun GamePadSettingsScreen(
    navigateBack: () -> Unit,
    viewModel: GeneralSettingsViewModel = viewModel(),
) {
    val emulationSettings by viewModel.emulationSettings.collectAsState()
    ScreenContent(appBarText = tr("Wii U GamePad"), navigateBack = navigateBack) {
        SingleSelection(
            label = tr("GamePad position"),
            choice = emulationSettings.gamePadPosition,
            onChoiceChanged = { viewModel.setGamePadPosition(it) },
            choiceToString = { gamePadPositionToString(it) },
            choices = GamePadPosition.entries,
        )
        if (emulationSettings.gamePadPosition == GamePadPosition.STREAM_OUT) {
            StreamOutSettings()
        } else {
            // Streamed, the device that receives has its own choice, in its menu.
            PadScalingSelection()
        }
    }
}
