package info.cemu.cemu.settings.input.device

import android.os.VibrationEffect
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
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
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.gccstream.GyroCentre
import info.cemu.cemu.nativeinterface.NativeInput

@Composable
fun DeviceInputSettingsScreen(navigateBack: () -> Unit) {
    DisposableEffect(Unit) {
        onDispose {
            NativeInput.saveInputs()
        }
    }

    val context = LocalContext.current
    val vibrator = remember { context.getDeviceVibrator() }

    ScreenContent(
        appBarText = tr("Device settings"),
        navigateBack = navigateBack,
    ) {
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

/** The vibration of this console itself, for the player who has its gyroscope and motor. */
@Composable
fun ConsoleRumbleSlider(modifier: Modifier = Modifier, enabled: Boolean = true) {
    DisposableEffect(Unit) {
        onDispose { NativeInput.saveInputs() }
    }
    val context = LocalContext.current
    Slider(
        modifier = modifier,
        enabled = enabled,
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
fun ConsoleMotionSensitivitySlider(modifier: Modifier = Modifier, enabled: Boolean = true) {
    Slider(
        modifier = modifier,
        enabled = enabled,
        label = tr("This console's motion sensitivity"),
        initialValue = { GyroCentre.sensitivity(GyroCentre.Source.CONSOLE) },
        steps = GyroCentre.SENSITIVITY_SLIDER_STEPS,
        valueFrom = GyroCentre.MIN_SENSITIVITY,
        valueTo = GyroCentre.MAX_SENSITIVITY,
        labelFormatter = { "$it%" },
        onValueChange = { GyroCentre.setSensitivity(GyroCentre.Source.CONSOLE, it) },
    )
}
