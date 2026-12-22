package info.cemu.cemu.settings.general

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import info.cemu.cemu.common.settings.GamePadPosition
import info.cemu.cemu.common.ui.components.Button
import info.cemu.cemu.common.ui.components.ScreenContent
import info.cemu.cemu.common.ui.components.SingleSelection
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.nativeinterface.NativeSettings

@Composable
fun GeneralSettingsScreen(
    navigateBack: () -> Unit,
    goToGamePathsSettings: () -> Unit,
    goToDataStorageSettings: () -> Unit,
    viewModel: GeneralSettingsViewModel = viewModel(),
) {
    val context = LocalContext.current

    val emulationSettings by viewModel.emulationSettings.collectAsState()
    val guiSettings by viewModel.guiSettings.collectAsState()

    ScreenContent(
        appBarText = tr("Wii U settings"),
        navigateBack = navigateBack,
    ) {
        // CemuDS-gcc: four frames of the same size, two by two, all on one screen.
        @Composable
        fun Row2(a: @Composable (Modifier) -> Unit, b: @Composable (Modifier) -> Unit) {
            androidx.compose.foundation.layout.Row(
                modifier = Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min),
            ) {
                a(Modifier.weight(1f).fillMaxHeight())
                b(Modifier.weight(1f).fillMaxHeight())
            }
        }
        val items: List<@Composable (Modifier) -> Unit> = listOf(
            { m ->
                Button(
                label = tr("Add game path"),
                description = tr("Add the root directory of your game(s). It will scan all directories in it for games"),
                onClick = dropUnlessResumed { goToGamePathsSettings() },
                    modifier = m,
                )
            },
            { m ->
                Button(
                label = tr("Data storage"),
                description = tr("Choose where Cemu stores saves, MLC, settings and cache"),
                onClick = dropUnlessResumed { goToDataStorageSettings() },
                    modifier = m,
                )
            },
            { m ->
                SingleSelection(
                label = tr("Language"),
                choice = guiSettings.language,
                onChoiceChanged = { viewModel.setLanguage(language = it, context) },
                choiceToString = { viewModel.languageToDisplayNameMap[it] ?: it },
                choices = viewModel.languages,
                    modifier = m,
                )
            },
            { m ->
                SingleSelection(
                label = tr("Console language"),
                initialChoice = NativeSettings::getConsoleLanguage,
                onChoiceChanged = NativeSettings::setConsoleLanguage,
                choiceToString = { consoleLanguageToString(it) },
                choices = listOf(
                    NativeSettings.ConsoleLanguage.JAPANESE,
                    NativeSettings.ConsoleLanguage.ENGLISH,
                    NativeSettings.ConsoleLanguage.FRENCH,
                    NativeSettings.ConsoleLanguage.GERMAN,
                    NativeSettings.ConsoleLanguage.ITALIAN,
                    NativeSettings.ConsoleLanguage.SPANISH,
                    NativeSettings.ConsoleLanguage.CHINESE,
                    NativeSettings.ConsoleLanguage.KOREAN,
                    NativeSettings.ConsoleLanguage.DUTCH,
                    NativeSettings.ConsoleLanguage.PORTUGUESE,
                    NativeSettings.ConsoleLanguage.RUSSIAN,
                    NativeSettings.ConsoleLanguage.TAIWANESE,
                ),
                    modifier = m,
                )
            },
        )
        Row2(items[0], items[1])
        Row2(items[2], items[3])
        // CemuDS-gcc: the app's colours, same frame size as the others.
        Row2(
            { m ->
                SingleSelection(
                    label = tr("Theme"),
                    choice = guiSettings.theme,
                    onChoiceChanged = { viewModel.setTheme(it) },
                    choiceToString = {
                        when (it) {
                            info.cemu.cemu.common.settings.AppTheme.SYSTEM -> tr("Follow the system")
                            info.cemu.cemu.common.settings.AppTheme.LIGHT -> tr("Day")
                            info.cemu.cemu.common.settings.AppTheme.DARK -> tr("Night")
                            info.cemu.cemu.common.settings.AppTheme.BLACK -> tr("Black (true blacks)")
                        }
                    },
                    choices = info.cemu.cemu.common.settings.AppTheme.entries,
                    modifier = m,
                )
            },
            { m -> androidx.compose.foundation.layout.Spacer(modifier = m) },
        )
    }
}

fun gamePadPositionToString(position: GamePadPosition) = when (position) {
    GamePadPosition.ABOVE -> tr("Above")
    GamePadPosition.BELOW -> tr("Below")
    GamePadPosition.LEFT -> tr("Left")
    GamePadPosition.RIGHT -> tr("Right")
    GamePadPosition.STREAM_OUT -> tr("Stream out (another device)")
}

private fun consoleLanguageToString(channels: Int): String = when (channels) {
    NativeSettings.ConsoleLanguage.JAPANESE -> tr("Japanese")
    NativeSettings.ConsoleLanguage.ENGLISH -> tr("English")
    NativeSettings.ConsoleLanguage.FRENCH -> tr("French")
    NativeSettings.ConsoleLanguage.GERMAN -> tr("German")
    NativeSettings.ConsoleLanguage.ITALIAN -> tr("Italian")
    NativeSettings.ConsoleLanguage.SPANISH -> tr("Spanish")
    NativeSettings.ConsoleLanguage.CHINESE -> tr("Chinese")
    NativeSettings.ConsoleLanguage.KOREAN -> tr("Korean")
    NativeSettings.ConsoleLanguage.DUTCH -> tr("Dutch")
    NativeSettings.ConsoleLanguage.PORTUGUESE -> tr("Portuguese")
    NativeSettings.ConsoleLanguage.RUSSIAN -> tr("Russian")
    NativeSettings.ConsoleLanguage.TAIWANESE -> tr("Taiwanese")
    else -> throw IllegalArgumentException("Invalid console language: $channels")
}
