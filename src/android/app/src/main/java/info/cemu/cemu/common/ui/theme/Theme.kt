package info.cemu.cemu.common.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme()

private val LightColorScheme = lightColorScheme()

@Composable
fun CemuTheme(
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    // CemuDS-gcc: the theme chosen in Wii U settings (system, day, night or black).
    val appSettings by info.cemu.cemu.common.settings.AppSettingsStore.dataStore.data
        .collectAsState(initial = null)
    val theme = appSettings?.guiSettings?.theme ?: info.cemu.cemu.common.settings.AppTheme.SYSTEM
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (theme) {
        info.cemu.cemu.common.settings.AppTheme.SYSTEM -> systemDark
        info.cemu.cemu.common.settings.AppTheme.LIGHT -> false
        else -> true
    }
    val baseScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val black = androidx.compose.ui.graphics.Color.Black
    val colorScheme = if (theme == info.cemu.cemu.common.settings.AppTheme.BLACK) {
        baseScheme.copy(
            background = black,
            surface = black,
            surfaceDim = black,
            surfaceContainerLowest = black,
            surfaceContainerLow = androidx.compose.ui.graphics.Color(0xFF0A0A0A),
            surfaceContainer = androidx.compose.ui.graphics.Color(0xFF101010),
            surfaceContainerHigh = androidx.compose.ui.graphics.Color(0xFF161616),
            surfaceContainerHighest = androidx.compose.ui.graphics.Color(0xFF1C1C1C),
        )
    } else baseScheme

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}