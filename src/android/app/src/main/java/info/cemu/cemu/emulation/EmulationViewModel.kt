package info.cemu.cemu.emulation

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import androidx.datastore.core.DataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import info.cemu.cemu.common.either.Either
import info.cemu.cemu.common.either.Error
import info.cemu.cemu.common.either.Success
import info.cemu.cemu.common.either.attemptWithContext
import info.cemu.cemu.common.either.bind
import info.cemu.cemu.common.either.mapError
import info.cemu.cemu.common.settings.AppSettings
import info.cemu.cemu.common.settings.AppSettingsStore
import info.cemu.cemu.common.settings.InputOverlayRect
import info.cemu.cemu.common.settings.InputOverlaySettings
import info.cemu.cemu.common.settings.OverlayInputConfig
import info.cemu.cemu.gccstream.GamePadEncoder
import info.cemu.cemu.gccstream.GamePadStreamServer
import info.cemu.cemu.gccstream.GamePadStreamSettings
import info.cemu.cemu.gccstream.StreamPads
import info.cemu.cemu.gccstream.StreamResolution
import info.cemu.cemu.gccstream.MainThreadWatchdog
import info.cemu.cemu.nativeinterface.NativeEmulation
import info.cemu.cemu.nativeinterface.NativeEmulation.PrepareTitleResult
import info.cemu.cemu.nativeinterface.NativeInput
import info.cemu.cemu.nativeinterface.NativeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SideMenuState(
    val isMotionEnabled: Boolean = false,
    val isTVReplacedWithPad: Boolean = false,
    val isPadVisible: Boolean = false,
    val isPadOnExternalDisplay: Boolean = false,
    val areScreensSwapped: Boolean = false,
    val isExternalScreenRotatedLeft: Boolean = false,
    val isInputOverlayVisible: Boolean = false,
)

class ConditionFlags(
    var isMainConditionMet: Boolean = false, var isPadConditionMet: Boolean = false
) {
    fun get(isMain: Boolean): Boolean {
        return if (isMain) isMainConditionMet else isPadConditionMet
    }

    fun set(isMain: Boolean, value: Boolean) {
        if (isMain) {
            isMainConditionMet = value
        } else {
            isPadConditionMet = value
        }
    }
}

sealed interface NativeError {
    data class SurfaceCreationError(val message: String) : NativeError
    data class RendererInitializationError(val message: String) : NativeError

    object GameFilesNotFoundError : NativeError
    object NoDiscKeysError : NativeError
    object NoTitleTikError : NativeError
    data class UnknownTilePrepareError(val launchPath: String) : NativeError
    data class SystemInitializationError(val message: String) : NativeError

    object LaunchingTitleError : NativeError
}

data class SurfaceDimensions(val width: Int = 1, val height: Int = 1)

class EmulationViewModel(
    private val launchPath: String,
    private val dataStore: DataStore<AppSettings> = AppSettingsStore.dataStore
) : ViewModel() {
    private val _emulationError = MutableStateFlow<NativeError?>(null)
    val emulationError = _emulationError.asStateFlow()

    // Motion is on by default when a player is a Wii U GamePad (it has a gyroscope).
    private val _sideMenuState = MutableStateFlow(
        SideMenuState(
            isMotionEnabled = (0 until NativeInput.MAX_CONTROLLERS).any {
                NativeInput.getControllerType(it) == NativeInput.EmulatedControllerType.VPAD
            }
        )
    )
    val sideMenuState = _sideMenuState.asStateFlow()

    private val _mainSurfaceDimensions = MutableStateFlow(SurfaceDimensions())
    val mainSurfaceDimensions = _mainSurfaceDimensions.asStateFlow()

    private val _padSurfaceDimensions = MutableStateFlow(SurfaceDimensions())
    val padSurfaceDimensions = _padSurfaceDimensions.asStateFlow()

    val isInputOverlayVisible =
        sideMenuState.map { it.isInputOverlayVisible }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                false,
            )

    init {
        // CemuDS-gcc: the streamed GamePad's motion centre chosen for this game.
        info.cemu.cemu.gccstream.GyroCentre.setGame(launchPath)
        viewModelScope.launch {
            val settings = dataStore.data.first()
            _sideMenuState.update {
                it.copy(
                    isPadVisible = settings.emulationSettings.isPadVisible,
                    isPadOnExternalDisplay = settings.emulationSettings.isPadOnExternalDisplay,
                    isExternalScreenRotatedLeft = settings.emulationSettings.isExternalScreenRotatedLeft,
                    isInputOverlayVisible = settings.inputOverlaySettings.isOverlayEnabled,
                )
            }
        }
    }

    val inputOverlaySettings = dataStore.data.map { it.inputOverlaySettings }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        InputOverlaySettings(),
    )

    fun saveInputOverlayRectangles(inputOverlayRectMap: Map<OverlayInputConfig, InputOverlayRect>) {
        viewModelScope.launch {
            dataStore.updateData {
                val overlaySettings =
                    it.inputOverlaySettings.copy(inputOverlayRectMap = inputOverlayRectMap)

                it.copy(inputOverlaySettings = overlaySettings)
            }
        }
    }

    fun resetInputOverlayLayout() {
        viewModelScope.launch {
            dataStore.updateData {
                val overlaySettings =
                    it.inputOverlaySettings.copy(inputOverlayRectMap = emptyMap())

                it.copy(inputOverlaySettings = overlaySettings)
            }
        }
    }

    fun updateSideMenuState(sideMenuState: SideMenuState) {
        val oldState = _sideMenuState.value
        _sideMenuState.value = sideMenuState

        if (oldState.isPadVisible != sideMenuState.isPadVisible ||
            oldState.isPadOnExternalDisplay != sideMenuState.isPadOnExternalDisplay ||
            oldState.isExternalScreenRotatedLeft != sideMenuState.isExternalScreenRotatedLeft
        ) {
            viewModelScope.launch {
                dataStore.updateData {
                    it.copy(
                        emulationSettings = it.emulationSettings.copy(
                            isPadVisible = sideMenuState.isPadVisible,
                            isPadOnExternalDisplay = sideMenuState.isPadOnExternalDisplay,
                            isExternalScreenRotatedLeft = sideMenuState.isExternalScreenRotatedLeft,
                        )
                    )
                }
            }
        }
    }

    /** The TV goes to the device that receives the GamePad, and the GamePad here; or back. */
    fun swapScreens() {
        val state = _sideMenuState.value
        if (state.isTVReplacedWithPad) NativeEmulation.setReplaceTVWithPadView(false)
        updateSideMenuState(state.copy(areScreensSwapped = !state.areScreensSwapped, isTVReplacedWithPad = false))
    }

    val gamePadPosition = dataStore.data.map { it.emulationSettings.gamePadPosition }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            null,
        )

    val destroyedSurfaces = ConditionFlags()
    var setSurfaces = ConditionFlags()

    private fun updateSurfaceDimensions(isMainCanvas: Boolean, width: Int, height: Int) {
        val newDimensions = SurfaceDimensions(
            width = width.coerceAtLeast(1),
            height = height.coerceAtLeast(1),
        )
        if (isMainCanvas) {
            _mainSurfaceDimensions.value = newDimensions
        } else {
            _padSurfaceDimensions.value = newDimensions
        }
    }

    private inner class CanvasSurfaceHolderCallback(val isMainCanvas: Boolean) :
        SurfaceHolder.Callback {

        override fun surfaceCreated(surfaceHolder: SurfaceHolder) {}

        override fun surfaceChanged(
            surfaceHolder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int,
        ) {
            // The GamePad window is the stream's while a device watches it.
            if (!isMainCanvas && padEncoder != null) return
            try {
                NativeEmulation.setSurfaceSize(width, height, isMainCanvas)
                updateSurfaceDimensions(isMainCanvas, width, height)

                if (setSurfaces.get(isMainCanvas)) {
                    return
                }

                NativeEmulation.setSurface(surfaceHolder.surface, isMainCanvas)
                val mainSurfaceWasDestroyed = destroyedSurfaces.get(isMain = true)

                if (mainSurfaceWasDestroyed && isMainCanvas) {
                    NativeEmulation.resumeTitle()
                }

                setSurfaces.set(isMainCanvas, true)

                val padSurfaceWasSet = setSurfaces.get(isMain = false)
                if ((!isMainCanvas && !mainSurfaceWasDestroyed) || (isMainCanvas && padSurfaceWasSet)) {
                    NativeEmulation.initializeSurface(isMainCanvas = false)
                }

                destroyedSurfaces.set(isMainCanvas, false)

                // Back from the background: the stream gets its GamePad window again.
                val encoder = padEncoder
                if (isMainCanvas && encoder != null && !setSurfaces.get(isMain = false)) {
                    attachPadSurface(encoder.inputSurface, encoder.width, encoder.height)
                }
            } catch (exception: NativeException) {
                _emulationError.value = NativeError.SurfaceCreationError(exception.message!!)
            }
        }

        override fun surfaceDestroyed(surfaceHolder: SurfaceHolder) {
            if (!isMainCanvas && padEncoder != null) return
            if (setSurfaces.get(isMain = false)) {
                NativeEmulation.clearPadSurface()
                setSurfaces.set(isMain = false, false)
                destroyedSurfaces.set(isMain = false, true)
            }

            if (isMainCanvas) {
                NativeEmulation.pauseTitle()

                setSurfaces.set(isMain = true, false)
                destroyedSurfaces.set(isMain = true, true)
            }
        }
    }

    // ---- "Show the second screen on it" (Gaming Control Center) ----

    private val _isPadStreaming = MutableStateFlow(false)

    /** While the GamePad screen goes to another device, it is not shown here. */
    val isPadStreaming = _isPadStreaming.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var padEncoder: GamePadEncoder? = null
    private val encoderLock = Any()

    /** Kept while the game runs: a device that comes back finds its size at once. */
    private var streamResolution = StreamResolution.P480
    private var padStreamServer: GamePadStreamServer? = null

    /** Gives Cemu [surface] as its GamePad window, as the on-screen pad view does. */
    private fun attachPadSurface(surface: Surface, width: Int, height: Int) {
        if (setSurfaces.get(isMain = false)) {
            NativeEmulation.clearPadSurface()
            setSurfaces.set(isMain = false, false)
        }
        NativeEmulation.setSurfaceSize(width, height, false)
        NativeEmulation.setSurface(surface, false)
        setSurfaces.set(isMain = false, true)
        if (setSurfaces.get(isMain = true) && !destroyedSurfaces.get(isMain = true)) {
            NativeEmulation.initializeSurface(isMainCanvas = false)
        }
        destroyedSurfaces.set(isMain = false, false)
    }

    private fun detachPadSurface() {
        if (setSurfaces.get(isMain = false)) {
            NativeEmulation.clearPadSurface()
            setSurfaces.set(isMain = false, false)
            destroyedSurfaces.set(isMain = false, true)
        }
    }

    private fun startPadStream() {
        if (padStreamServer != null || !GamePadStreamSettings.isStreamOut()) return
        MainThreadWatchdog.start()
        val listener = object : GamePadStreamServer.Listener {
            // Called on the network threads. The main thread is never waited for: a blocked
            // main thread froze the game (ANR) while a device came and went.
            override fun onDeviceReady(attach: (GamePadEncoder) -> Unit): Boolean = synchronized(encoderLock) {
                val encoder = padEncoder ?: startEncoder() ?: return false
                attach(encoder)
                true
            }

            private fun newEncoder(): GamePadEncoder? {
                val server = padStreamServer ?: return null
                return try {
                    GamePadEncoder(
                        streamResolution.width,
                        streamResolution.height,
                        GamePadStreamSettings.BIT_RATE,
                        GamePadStreamSettings.FRAME_RATE,
                        server::sendFrame,
                    )
                } catch (e: Exception) {
                    Log.w("GamePadStream", "encoder failed: $e")
                    null
                }
            }

            private fun startEncoder(): GamePadEncoder? {
                val encoder = newEncoder() ?: return null
                padEncoder = encoder
                GamePadStreamSettings.wifiLock?.acquire()
                mainHandler.post {
                    if (padEncoder !== encoder) return@post
                    // The on-screen pad view goes away (and gives back the pad window).
                    _isPadStreaming.value = true
                    attachPadSurface(encoder.inputSurface, encoder.width, encoder.height)
                }
                return encoder
            }

            override fun onResolution(height: Int) {
                synchronized(encoderLock) {
                    val wanted = StreamResolution.ofHeight(height)
                    val old = padEncoder ?: return
                    if (wanted.height == old.height) return
                    val previous = streamResolution
                    streamResolution = wanted
                    val encoder = newEncoder()
                    if (encoder == null) {
                        // This console cannot: the image stays as it is.
                        streamResolution = previous
                        return
                    }
                    Log.i("GamePadStream", "image: ${encoder.width} x ${encoder.height}")
                    padEncoder = encoder
                    padStreamServer?.changeEncoder(encoder)
                    mainHandler.post {
                        // Cemu leaves the old window before it goes, whatever happened meanwhile.
                        detachPadSurface()
                        if (padEncoder === encoder) {
                            _isPadStreaming.value = true
                            attachPadSurface(encoder.inputSurface, encoder.width, encoder.height)
                        }
                        Thread({ old.release() }, "GamePadStream-release").start()
                    }
                }
            }

            override fun onDeviceGone() {
                val encoder = synchronized(encoderLock) {
                    padEncoder.also { padEncoder = null }
                } ?: return
                GamePadStreamSettings.wifiLock?.release()
                mainHandler.post {
                    detachPadSurface()
                    _isPadStreaming.value = false
                    // Nobody shows the TV any more: it comes back here.
                    if (_sideMenuState.value.areScreensSwapped) swapScreens()
                    // Released away from the main thread: it waits for the encoder's thread.
                    Thread({ encoder.release() }, "GamePadStream-release").start()
                }
            }

            override fun onPlayerJoined(player: Int) {
                mainHandler.post { StreamPads.connect(player) }
            }

            override fun onPlayerLeft(player: Int) {
                mainHandler.post { StreamPads.disconnect(player) }
            }

            override fun onKey(player: Int, keyCode: Int, isPressed: Boolean) =
                StreamPads.onKey(player, keyCode, isPressed)

            override fun onAxis(player: Int, axis: Int, value: Float) =
                StreamPads.onAxis(player, axis, value)

            override fun onMotion(values: FloatArray) = StreamPads.onMotion(values)

            // CemuDS-gcc: the device's menu.
            override fun onCommand(player: Int, command: Int, value: Int) {
                when (command) {
                    GamePadStreamServer.CMD_HOME -> StreamPads.onHome(value != 0)
                    GamePadStreamServer.CMD_RECENTER -> NativeInput.resetDeviceMotion()
                    GamePadStreamServer.CMD_SET_CENTRE -> {
                        info.cemu.cemu.gccstream.GyroCentre.setFromCurrent()
                        NativeInput.resetDeviceMotion()
                    }
                    GamePadStreamServer.CMD_CLEAR_CENTRE -> {
                        info.cemu.cemu.gccstream.GyroCentre.clear()
                        NativeInput.resetDeviceMotion()
                    }
                    GamePadStreamServer.CMD_SWAP_SCREENS -> mainHandler.post { swapScreens() }
                    GamePadStreamServer.CMD_WHOLE_SOUND ->
                        NativeEmulation.setStreamedSoundWholeGame(value != 0)
                    GamePadStreamServer.CMD_PAD_VOLUME ->
                        info.cemu.cemu.nativeinterface.NativeSettings.setAudioDeviceVolume(value.coerceIn(0, 100), false)
                    GamePadStreamServer.CMD_BIT_RATE ->
                        padStreamServer?.setBitRate(padEncoder, value.coerceIn(500_000, GamePadStreamSettings.MAX_BIT_RATE))
                }
            }

            override fun onTouch(action: Int, x: Float, y: Float) {
                // The device shows the TV, which is not a touch screen; a finger is still lifted.
                if (_sideMenuState.value.areScreensSwapped && action != 2) return
                val encoder = padEncoder ?: return
                val px = (x * encoder.width).toInt()
                val py = (y * encoder.height).toInt()
                when (action) {
                    0 -> NativeInput.onTouchDown(px, py, false)
                    1 -> NativeInput.onTouchMove(px, py, false)
                    else -> NativeInput.onTouchUp(px, py, false)
                }
            }
        }
        padStreamServer = GamePadStreamServer(listener).also { server ->
            StreamPads.rumbleSink = server::sendRumble
            server.start()
        }
    }

    /** The GamePad setting changed during the game: starts or stops the stream at once. */
    fun setStreamOut(enabled: Boolean) {
        if (enabled) {
            if (_isEmulationInitialized.value) startPadStream()
        } else {
            StreamPads.rumbleSink = null
            // Its sessions end by themselves: onPlayerLeft, then onDeviceGone frees the encoder.
            padStreamServer?.stop()
            padStreamServer = null
        }
    }

    private fun stopPadEncoder() {
        val encoder = synchronized(encoderLock) { padEncoder.also { padEncoder = null } }
        if (encoder != null) {
            GamePadStreamSettings.wifiLock?.release()
            detachPadSurface()
            encoder.release()
        }
        _isPadStreaming.value = false
    }

    override fun onCleared() {
        StreamPads.rumbleSink = null
        padStreamServer?.stop()
        padStreamServer = null
        stopPadEncoder()
        super.onCleared()
    }

    val mainHolderCallback: SurfaceHolder.Callback = CanvasSurfaceHolderCallback(true)
    val padHolderCallback: SurfaceHolder.Callback = CanvasSurfaceHolderCallback(false)

    private suspend fun initializeSystems() = attemptWithContext(Dispatchers.IO) {
        NativeEmulation.initializeSystems()
    }.mapError { NativeError.SystemInitializationError(it) }

    private suspend fun initializeRenderer() = attemptWithContext(Dispatchers.IO) {
        NativeEmulation.initializeRenderer()
        NativeEmulation.initializeSurface(isMainCanvas = true)
    }.mapError { NativeError.RendererInitializationError(it) }

    private suspend fun prepareTitle(): Either<Unit, NativeError> =
        attemptWithContext(Dispatchers.IO) {
            // CemuDS-gcc: the game must find the saves already synced.
            info.cemu.cemu.common.storage.CemuDataStorage.awaitStartupSync()
            NativeEmulation.prepareTitle(launchPath)
        }
            .fold(
                onSuccess = { result ->
                    when (result) {
                        PrepareTitleResult.SUCCESSFUL -> Success(Unit)
                        PrepareTitleResult.ERROR_GAME_BASE_FILES_NOT_FOUND -> Error(NativeError.GameFilesNotFoundError)
                        PrepareTitleResult.ERROR_NO_DISC_KEY -> Error(NativeError.NoDiscKeysError)
                        PrepareTitleResult.ERROR_NO_TITLE_TIK -> Error(NativeError.NoTitleTikError)
                        else -> Error(NativeError.UnknownTilePrepareError(launchPath))
                    }
                },
                onError = { Error(NativeError.UnknownTilePrepareError(launchPath)) }
            )

    private suspend fun launchTitle() =
        attemptWithContext(Dispatchers.IO) { NativeEmulation.launchTitle() }
            .mapError { NativeError.LaunchingTitleError }

    private val _isEmulationInitialized = MutableStateFlow(false)
    val isEmulationInitialized = _isEmulationInitialized.asStateFlow()
    private var emulationInitializationJob: Job? = null
    fun initializeEmulation() {
        if (_isEmulationInitialized.value || emulationInitializationJob != null) {
            return
        }

        emulationInitializationJob = viewModelScope.launch {
            prepareTitle()
                .bind { initializeSystems() }
                .bind { initializeRenderer() }
                .bind { launchTitle() }
                .onError { _emulationError.value = it }

            _isEmulationInitialized.value = true
            startPadStream()
        }
    }

    companion object {
        val LAUNCH_PATH_KEY = object : CreationExtras.Key<String> {}
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                EmulationViewModel(
                    this[LAUNCH_PATH_KEY] as String
                )
            }
        }
    }
}
