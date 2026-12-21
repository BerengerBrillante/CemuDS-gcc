package info.cemu.cemu.settings.inputoverlay

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import info.cemu.cemu.common.settings.OverlayInputConfig
import info.cemu.cemu.common.ui.components.Header
import info.cemu.cemu.common.ui.components.ScreenContent
import info.cemu.cemu.common.ui.components.SingleSelection
import info.cemu.cemu.common.ui.components.Slider
import info.cemu.cemu.common.ui.components.Toggle
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.nativeinterface.NativeInput

private val ControllerIndexChoices = (0..<NativeInput.MAX_CONTROLLERS).toList()

@Composable
fun InputOverlaySettingsScreen(
    viewModel: InputOverlaySettingsViewModel = viewModel(),
    navigateBack: () -> Unit,
) {
    val overlaySettings by viewModel.overlaySettings.collectAsState()

    @Composable
    fun VisibleInputToggle(inputName: String, input: OverlayInputConfig) {
        Toggle(
            label = inputName,
            checked = overlaySettings.inputVisibilityMap[input] ?: true,
            onCheckedChanged = { viewModel.setInputVisibility(input, it) }
        )
    }

    ScreenContent(
        appBarText = tr("Input overlay settings"),
        navigateBack = navigateBack
    ) {
        // CemuDS-gcc: two columns, then the visible inputs on three.
        info.cemu.cemu.common.ui.components.SettingsColumns(left = {
            Toggle(
                label = tr("Input overlay"),
                description = tr("Enable input overlay"),
                checked = overlaySettings.isOverlayEnabled,
                onCheckedChanged = { viewModel.setOverlayEnabled(it) }
            )
            Slider(
                label = tr("Inputs opacity"),
                value = overlaySettings.alpha,
                valueFrom = 0,
                steps = 16,
                valueTo = 255,
                onValueChange = { viewModel.setAlpha(it) },
                labelFormatter = { it.toString() },
            )
        }, right = {
            SingleSelection(
                label = tr("Overlay controller"),
                choice = overlaySettings.controllerIndex,
                choices = ControllerIndexChoices,
                choiceToString = { tr("Controller {0}", it + 1) },
                onChoiceChanged = { viewModel.setControllerIndex(it) },
            )
            Toggle(
                label = tr("Vibrate"),
                description = tr("Enable vibrate on touch"),
                checked = overlaySettings.isVibrateOnTouchEnabled,
                onCheckedChanged = { viewModel.setVibrateOnTouch(it) }
            )
        })

        Header(tr("Visible Inputs"))

        info.cemu.cemu.common.ui.components.GridRows(
            items = listOf(
                "A" to OverlayInputConfig.BUTTON_A,
                "B" to OverlayInputConfig.BUTTON_B,
                "X" to OverlayInputConfig.BUTTON_X,
                "Y" to OverlayInputConfig.BUTTON_Y,
                "1" to OverlayInputConfig.BUTTON_ONE,
                "2" to OverlayInputConfig.BUTTON_TWO,
                "C" to OverlayInputConfig.BUTTON_C,
                "Z" to OverlayInputConfig.BUTTON_Z,
                tr("Home") to OverlayInputConfig.BUTTON_HOME,
                "L" to OverlayInputConfig.BUTTON_L,
                "R" to OverlayInputConfig.BUTTON_R,
                tr("Left stick click") to OverlayInputConfig.BUTTON_L_STICK_CLICK,
                tr("Right stick click") to OverlayInputConfig.BUTTON_R_STICK_CLICK,
                tr("Plus") to OverlayInputConfig.BUTTON_PLUS,
                tr("Minus") to OverlayInputConfig.BUTTON_MINUS,
                "ZL" to OverlayInputConfig.BUTTON_ZL,
                "ZR" to OverlayInputConfig.BUTTON_ZR,
                tr("Blow mic") to OverlayInputConfig.BUTTON_BLOW_MIC,
                tr("Left joystick") to OverlayInputConfig.JOYSTICK_LEFT,
                tr("Right joystick") to OverlayInputConfig.JOYSTICK_RIGHT,
                tr("D-pad") to OverlayInputConfig.DPAD,
            ),
            columns = 3,
        ) { (name, input) ->
            androidx.compose.foundation.layout.Box(modifier = androidx.compose.ui.Modifier.weight(1f)) {
                VisibleInputToggle(name, input)
            }
        }
    }
}
