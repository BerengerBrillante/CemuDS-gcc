// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.settings.general

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import info.cemu.cemu.common.ui.components.SingleSelection
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.nativeinterface.NativeSettings.FullscreenScaling

/** How the GamePad's image fills its screen: in the graphics settings and in Wii U GamePad. */
@Composable
fun PadScalingSelection(viewModel: GeneralSettingsViewModel = viewModel()) {
    val settings by viewModel.emulationSettings.collectAsState()
    SingleSelection(
        label = tr("GamePad screen scaling"),
        choice = settings.padScaling,
        onChoiceChanged = { viewModel.setPadScaling(it) },
        choiceToString = {
            when (it) {
                FullscreenScaling.KEEP_ASPECT_RATIO -> tr("Keep aspect ratio")
                FullscreenScaling.STRETCH -> tr("Stretch")
                else -> tr("Same as main screen")
            }
        },
        choices = listOf(
            FullscreenScaling.SAME_AS_MAIN_SCREEN,
            FullscreenScaling.KEEP_ASPECT_RATIO,
            FullscreenScaling.STRETCH,
        ),
    )
}
