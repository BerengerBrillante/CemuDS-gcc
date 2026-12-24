package info.cemu.cemu.settings.input.device

import android.os.VibrationEffect
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import info.cemu.cemu.R
import info.cemu.cemu.common.android.context.getDeviceVibrator
import info.cemu.cemu.common.ui.components.ScreenContent
import info.cemu.cemu.common.ui.components.SingleSelection
import info.cemu.cemu.common.ui.components.Slider
import info.cemu.cemu.common.ui.components.settingFrame
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.gccstream.GyroCentre
import info.cemu.cemu.nativeinterface.NativeInput

private val ControllerIndexChoices = (0..<NativeInput.MAX_CONTROLLERS).toList()

@Composable
fun DeviceInputSettingsScreen(navigateBack: () -> Unit) {
    DisposableEffect(Unit) {
        onDispose {
            NativeInput.saveInputs()
        }
    }

    val context = LocalContext.current
    val vibrator = remember { context.getDeviceVibrator() }
    var deviceControllerIndex by remember { mutableIntStateOf(NativeInput.getDeviceControllerIndex()) }
    val deviceControllerType = remember(deviceControllerIndex) {
        NativeInput.getControllerType(deviceControllerIndex)
    }

    ScreenContent(
        appBarText = tr("Device settings"),
        navigateBack = navigateBack,
    ) {
        SingleSelection(
            label = tr("Device controller"),
            initialChoice = { NativeInput.getDeviceControllerIndex() },
            choices = ControllerIndexChoices,
            isChoiceEnabled = { !NativeInput.isControllerDisabled(it) },
            choiceToString = { tr("Controller {0}", it + 1) },
            onChoiceChanged = {
                deviceControllerIndex = it
                NativeInput.setDeviceControllerIndex(it)
            }
        )

        if (deviceControllerType != NativeInput.EmulatedControllerType.VPAD) {
            Row(
                modifier = Modifier.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                )

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = tr("To use motion input, the controller type must be set to Wii U GamePad"),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Slider(
            label = tr("Rumble"),
            initialValue = { (NativeInput.getDeviceRumble() * 100f).toInt() },
            steps = 19,
            valueFrom = 0,
            valueTo = 100,
            labelFormatter = { "$it%" },
            onValueChange = {
                val rumble = it / 100f

                NativeInput.setDeviceRumble(rumble)

                val amplitude = (255 * rumble).toInt()
                vibrator.cancel()
                if (amplitude in 1..255) {
                    vibrator.vibrate(VibrationEffect.createOneShot(500L, amplitude))
                }
            },
        )
    }
}

/** CemuDS-gcc, in each player's page: motion and vibration are on by default. */
@Composable
fun MotionInfoFrame(controllerType: Int, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Column(
        modifier = modifier.settingFrame().padding(8.dp),
    ) {
        Text(
            modifier = Modifier.padding(vertical = 8.dp),
            text = tr("Motion and vibration"),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            modifier = Modifier.padding(vertical = 8.dp),
            text = if (controllerType == NativeInput.EmulatedControllerType.VPAD ||
                controllerType == NativeInput.EmulatedControllerType.WIIMOTE)
                tr("On by default for every controller of this player that has them.")
            else tr("This type has no motion, as on the Wii U. Vibration is on."),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The vibration of this console itself, for the player who has its gyroscope and motor. */
@Composable
fun ConsoleRumbleSlider(modifier: Modifier = Modifier) {
    DisposableEffect(Unit) {
        onDispose { NativeInput.saveInputs() }
    }
    val context = LocalContext.current
    Slider(
        modifier = modifier,
        label = tr("This console's rumble"),
        initialValue = { (NativeInput.getDeviceRumble() * 100f).toInt() },
        steps = 19,
        valueFrom = 0,
        valueTo = 100,
        labelFormatter = { "$it%" },
        onValueChange = {
            NativeInput.setDeviceRumble(it / 100f)
            info.cemu.cemu.emulation.input.Rumble.test(context, null, it)
        },
    )
}

/** CemuDS-gcc: how far a gesture with this console moves the GamePad. A streamed GamePad has its own. */
@Composable
fun ConsoleMotionSensitivitySlider(modifier: Modifier = Modifier) {
    Slider(
        modifier = modifier,
        label = tr("This console's motion sensitivity"),
        initialValue = { GyroCentre.sensitivity(GyroCentre.Source.CONSOLE) },
        steps = GyroCentre.SENSITIVITY_SLIDER_STEPS,
        valueFrom = GyroCentre.MIN_SENSITIVITY,
        valueTo = GyroCentre.MAX_SENSITIVITY,
        labelFormatter = { "$it%" },
        onValueChange = { GyroCentre.setSensitivity(GyroCentre.Source.CONSOLE, it) },
    )
}
