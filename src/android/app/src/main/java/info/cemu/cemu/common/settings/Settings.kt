package info.cemu.cemu.common.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.MultiProcessDataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.dataStoreFile
import info.cemu.cemu.common.ui.localization.DEFAULT_LANGUAGE
import info.cemu.cemu.nativeinterface.NativeSettings
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

@Serializable
data class EmulationSettings(
    val gamePadPosition: GamePadPosition = GamePadPosition.RIGHT,
    val isPadVisible: Boolean = false,
    val isPadOnExternalDisplay: Boolean = false,
    // CemuDS-gcc: a second screen shows the GamePad, unless the user keeps it for something else.
    val isSecondScreenUsed: Boolean = true,
    // No longer used, the image never turned. Kept: without it, a settings file that has it cannot be read.
    val isExternalScreenRotatedLeft: Boolean = false,
    /** CemuDS-gcc: NativeSettings.FullscreenScaling. Kept here, not in Cemu's file: the game runs in another process. */
    val padScaling: Int = NativeSettings.FullscreenScaling.SAME_AS_MAIN_SCREEN,
    /** The same on the device that receives the GamePad. */
    val streamScaling: Int = NativeSettings.FullscreenScaling.KEEP_ASPECT_RATIO,
    /** When it was last chosen on this console: a device takes each choice once, then may change it in its own menu. */
    val streamScalingChosenAt: Long = 0,
)

@Serializable
data class GuiSettings(
    val language: String = systemLanguage(),
    // CemuDS-gcc: day, night, or black with true blacks.
    val theme: AppTheme = AppTheme.SYSTEM,
)

@Serializable
enum class AppTheme { SYSTEM, LIGHT, DARK, BLACK }

@Serializable
data class StorageSettings(
    val dataRootPath: String? = null,
    val customRootUri: String? = null,
    val mirrorRootPath: String? = null,
    val pendingDeleteDataRootPath: String? = null,
    val isSaveMirrorDirty: Boolean = false,
    val lastSaveSyncAtMillis: Long? = null,
    val lastManualSyncAtMillis: Long? = null,
    @Deprecated("Kept only to decode settings written by older data-storage prototypes.")
    val isMirrorDirty: Boolean = false,
    val lastStorageError: String? = null,
    // CemuDS-gcc: the folder of Gaming Control Center's save vault (SAF tree), if chosen.
    val gccSavesUri: String? = null,
    val lastGccSyncAtMillis: Long? = null,
)

@Serializable
data class InputOverlayRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

@Serializable
data class InputOverlaySettings(
    val isVibrateOnTouchEnabled: Boolean = false,
    val isOverlayEnabled: Boolean = false,
    val controllerIndex: Int = 0,
    val alpha: Int = 64,
    val inputVisibilityMap: Map<OverlayInputConfig, Boolean> = emptyMap(),
    val inputOverlayRectMap: Map<OverlayInputConfig, InputOverlayRect> = emptyMap(),
)

@Serializable
data class AppSettings(
    val guiSettings: GuiSettings = GuiSettings(),
    val emulationSettings: EmulationSettings = EmulationSettings(),
    val storageSettings: StorageSettings = StorageSettings(),
    val inputOverlaySettings: InputOverlaySettings = InputOverlaySettings(),
    val hotkeySettings: Map<HotkeyAction, HotkeyCombo> = emptyMap(),
)

object AppSettingsSerializer : Serializer<AppSettings> {
    override val defaultValue: AppSettings = AppSettings()

    override suspend fun readFrom(input: InputStream): AppSettings = try {
        Json.decodeFromString<AppSettings>(input.readBytes().decodeToString())
    } catch (_: Exception) {
        defaultValue
    }

    override suspend fun writeTo(t: AppSettings, output: OutputStream) {
        output.write(Json.encodeToString(t).encodeToByteArray())
    }
}

object AppSettingsStore {
    private lateinit var _dataStore: DataStore<AppSettings>
    val dataStore: DataStore<AppSettings>
        get() = _dataStore

    fun init(context: Context) {
        _dataStore = MultiProcessDataStoreFactory.create(
            serializer = AppSettingsSerializer,
            corruptionHandler = null,
            produceFile = { context.dataStoreFile("appSettings.json") },
        )
    }
}

/** CemuDS-gcc: the console's language when the app is fully translated in it, else English. */
private fun systemLanguage(): String =
    java.util.Locale.getDefault().language.takeIf { it == "fr" || it == "es" } ?: DEFAULT_LANGUAGE
