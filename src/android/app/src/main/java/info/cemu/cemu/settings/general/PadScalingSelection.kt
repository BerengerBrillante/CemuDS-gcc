// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.settings.general

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import info.cemu.cemu.common.ui.components.SingleSelection
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.nativeinterface.NativeSettings.FullscreenScaling

/** The ways a 16:9 image fills a screen of another shape. */
val PAD_SCALINGS = listOf(FullscreenScaling.KEEP_ASPECT_RATIO, FullscreenScaling.STRETCH, FullscreenScaling.ZOOM)

fun padScalingToString(scaling: Int): String = when (scaling) {
    FullscreenScaling.KEEP_ASPECT_RATIO -> tr("Black bars")
    FullscreenScaling.STRETCH -> tr("Stretch")
    FullscreenScaling.ZOOM -> tr("Zoom")
    else -> tr("Same as main screen")
}

/** How the GamePad's image fills its screen: in the graphics settings and in Wii U GamePad. */
@Composable
fun PadScalingSelection(viewModel: GeneralSettingsViewModel = viewModel()) {
    val settings by viewModel.emulationSettings.collectAsState()
    SingleSelection(
        label = tr("GamePad screen scaling"),
        choice = settings.padScaling,
        onChoiceChanged = { viewModel.setPadScaling(it) },
        choiceToString = { padScalingToString(it) },
        choices = listOf(FullscreenScaling.SAME_AS_MAIN_SCREEN) + PAD_SCALINGS,
    )
}

/** The same, on the device that receives the GamePad. It also has it in its own menu. */
@Composable
fun StreamScalingSelection(viewModel: GeneralSettingsViewModel = viewModel()) {
    val settings by viewModel.emulationSettings.collectAsState()
    SingleSelection(
        label = tr("GamePad screen scaling"),
        choice = settings.streamScaling,
        onChoiceChanged = { viewModel.setStreamScaling(it) },
        choiceToString = { padScalingToString(it) },
        choices = PAD_SCALINGS,
    )
}
