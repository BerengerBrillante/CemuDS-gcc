package info.cemu.cemu.emulation

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import info.cemu.cemu.nativeinterface.NativeSettings.FullscreenScaling
import info.cemu.cemu.settings.general.PAD_SCALINGS
import info.cemu.cemu.settings.general.padScalingToString
import info.cemu.cemu.R
import info.cemu.cemu.common.android.display.DisplayUtils
import info.cemu.cemu.common.settings.GamePadPosition
import info.cemu.cemu.common.settings.HotkeyAction
import info.cemu.cemu.common.ui.extensions.showMessage
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.gccstream.SplitPlayers
import info.cemu.cemu.gccstream.StreamView
import info.cemu.cemu.gccstream.streamViewToString
import info.cemu.cemu.emulation.emulatedusbdevices.EmulatedUSBDevicesDialog
import info.cemu.cemu.emulation.input.HotkeyManager
import info.cemu.cemu.emulation.inputoverlay.InputOverlaySurface
import info.cemu.cemu.emulation.inputoverlay.InputOverlaySurfaceView
import info.cemu.cemu.emulation.inputoverlay.InputOverlaySurfaceView.InputMode.DEFAULT
import info.cemu.cemu.emulation.inputoverlay.InputOverlaySurfaceView.InputMode.EDIT_POSITION
import info.cemu.cemu.emulation.inputoverlay.InputOverlaySurfaceView.InputMode.EDIT_SIZE
import info.cemu.cemu.gccstream.GyroCentre
import info.cemu.cemu.nativeinterface.NativeEmulation
import info.cemu.cemu.nativeinterface.NativeInput
import kotlinx.coroutines.launch

@Composable
fun EmulationScreen(
    gamePath: String,
    setMotionSensorEnabled: (Boolean) -> Unit,
    setInputListeningEnabled: (Boolean) -> Unit,
    onQuit: () -> Unit,
    viewModel: EmulationViewModel = viewModel(
        factory = EmulationViewModel.Factory, extras = MutableCreationExtras().apply {
            set(EmulationViewModel.LAUNCH_PATH_KEY, gamePath)
        }),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showQuitConfirmationDialog by remember { mutableStateOf(false) }
    var inputOverlayInputMode by rememberSaveable { mutableStateOf(DEFAULT) }
    var showEmulatedUSBDevices by remember { mutableStateOf(false) }
    var showGamePadSettings by remember { mutableStateOf(false) }
    var showControllers by remember { mutableStateOf(false) }
    var showNfcTagDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val emulationError by viewModel.emulationError.collectAsState()
    val isEmulationInitialized by viewModel.isEmulationInitialized.collectAsState()
    val sideMenuState by viewModel.sideMenuState.collectAsState()
    val gamePadPosition by viewModel.gamePadPosition.collectAsState()
    val isPadStreaming by viewModel.isPadStreaming.collectAsState()

    // CemuDS-gcc: with a second screen, the GamePad goes there by itself: nothing to choose in the menu.
    // It can be turned off, to watch a video on that screen: the console then has a single screen for the game.
    val secondDisplay = (LocalContext.current as? Activity)?.let { rememberPadDisplay(it) }
    val padDisplay = secondDisplay.takeIf { sideMenuState.isSecondScreenUsed }
    val hasSecondScreen = secondDisplay != null && !isPadStreaming && gamePadPosition != GamePadPosition.STREAM_OUT
    var hasMotionCentre by remember { mutableStateOf(GyroCentre.isSet(GyroCentre.Source.CONSOLE)) }
    val isPadStreamed = isPadStreaming || gamePadPosition == GamePadPosition.STREAM_OUT
    val areBothScreensShown by rememberUpdatedState((hasSecondScreen && padDisplay != null) || isPadStreaming)
    LaunchedEffect(areBothScreensShown) {
        val state = viewModel.sideMenuState.value
        if (areBothScreensShown && state.isTVReplacedWithPad) {
            viewModel.updateSideMenuState(state.copy(isTVReplacedWithPad = false))
            NativeEmulation.setReplaceTVWithPadView(false)
        }
        // The second screen is gone with the TV on it: the TV comes back here.
        if (!areBothScreensShown && state.areScreensSwapped) viewModel.swapScreens()
    }

    // CemuDS-gcc: two-finger double tap = show screen (TV <-> GamePad).
    LaunchedEffect(Unit) {
        info.cemu.cemu.emulation.input.TouchShortcuts.showScreen.collect {
            // Second screen, or streamed to another device: both are visible, so they are swapped.
            if (areBothScreensShown) {
                viewModel.swapScreens()
                return@collect
            }
            val state = viewModel.sideMenuState.value
            viewModel.updateSideMenuState(state.copy(isTVReplacedWithPad = !state.isTVReplacedWithPad))
            NativeEmulation.setReplaceTVWithPadView(!state.isTVReplacedWithPad)
        }
    }
    LaunchedEffect(Unit) {
        // CemuDS-gcc: always on, there is nothing to choose.
        setMotionSensorEnabled(true)
    }
    val isInputOverlayVisible by viewModel.isInputOverlayVisible.collectAsState()
    val inputOverlaySettings by viewModel.inputOverlaySettings.collectAsState()


    fun closeDrawer() {
        scope.launch {
            drawerState.close()
        }
    }

    suspend fun toggleMenu() {
        drawerState.apply {
            if (isClosed) {
                open()
            } else {
                close()
            }
        }
    }

    BackHandler {
        if (drawerState.isAnimationRunning) {
            return@BackHandler
        }

        scope.launch {
            toggleMenu()
        }
    }

    LaunchedEffect(gamePadPosition, isEmulationInitialized) {
        gamePadPosition?.let { viewModel.setStreamOut(it == GamePadPosition.STREAM_OUT) }
    }

    LaunchedEffect(drawerState.isClosed, showControllers) {
        setInputListeningEnabled(drawerState.isClosed && !showControllers)
    }

    // CemuDS-gcc: this player's part of the TV. Never on a stream: each device has its own.
    val gameView by GameView.choice.collectAsState()
    val splitPlayers by GameView.players.collectAsState()
    LaunchedEffect(gameView, splitPlayers, isPadStreaming) {
        NativeEmulation.setTvPart(gameView.shown(splitPlayers).toTvPart(gameView.zoom, onPad = !isPadStreaming))
    }
    // A controller may have come or gone.
    LaunchedEffect(drawerState.isClosed) { GameView.updatePlayers() }

    LaunchedEffect(sideMenuState.areScreensSwapped) {
        NativeEmulation.setSwapScreens(sideMenuState.areScreensSwapped)
    }

    LaunchedEffect(Unit) {
        HotkeyManager.actions.collect { action ->
            when (action) {
                HotkeyAction.QUIT -> showQuitConfirmationDialog = true
                HotkeyAction.TOGGLE_MENU -> toggleMenu()
                HotkeyAction.SHOW_EMULATED_USB_DEVICES_DIALOG -> showEmulatedUSBDevices = true
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .width(IntrinsicSize.Max)
                        .verticalScroll(rememberScrollState())
                ) {
                    EmulationSideMenuContent(
                        sideMenuState = sideMenuState,
                        hasSecondScreen = hasSecondScreen,
                        areBothScreensShown = areBothScreensShown,
                        isMenuClosed = drawerState.isClosed,
                        isPadStreamed = isPadStreamed,
                        canScalePad = isPadStreamed || padDisplay != null || sideMenuState.isPadVisible,
                        // The menu stays open, to try them.
                        onPadScalingChange = { viewModel.setPadScaling(it, isPadStreamed) },
                        // Streamed, the GamePad's motion is centred from the menu of the device.
                        canCentreMotion = !isPadStreaming,
                        hasMotionCentre = hasMotionCentre,
                        onSetMotionCentre = {
                            val wheel = NativeInput.usesWheelMotion()
                            val isDone = GyroCentre.setFromCurrent(GyroCentre.Source.CONSOLE, wheel)
                            if (isDone) NativeInput.resetDeviceMotion()
                            hasMotionCentre = GyroCentre.isSet(GyroCentre.Source.CONSOLE)
                            snackbarHostState.showMessage(
                                scope,
                                if (isDone) tr("Motion centre saved for this game.")
                                else tr("Hold the console upright, facing you, then try again."),
                            )
                            closeDrawer()
                        },
                        onClearMotionCentre = {
                            GyroCentre.clear(GyroCentre.Source.CONSOLE)
                            hasMotionCentre = false
                            NativeInput.resetDeviceMotion()
                            closeDrawer()
                        },
                        updateState = {
                            viewModel.updateSideMenuState(it)
                            NativeEmulation.setReplaceTVWithPadView(it.isTVReplacedWithPad)
                            closeDrawer()
                        },
                        onEditInputOverlay = {
                            snackbarHostState.showMessage(scope, tr("Edit input positions"))
                            inputOverlayInputMode = EDIT_POSITION
                            closeDrawer()
                        },
                        onResetInputOverlay = {
                            viewModel.resetInputOverlayLayout()
                            closeDrawer()
                        },
                        onQuit = {
                            showQuitConfirmationDialog = true
                            closeDrawer()
                        },
                        onShowEmulatedUSBDevices = {
                            showEmulatedUSBDevices = true
                            closeDrawer()
                        },
                        onShowControllers = {
                            showControllers = true
                            closeDrawer()
                        },
                        onShowGamePadSettings = {
                            showGamePadSettings = true
                            closeDrawer()
                        },
                        onWiiUHome = {
                            closeDrawer()
                            // Player 1, once the menu is closed.
                            info.cemu.cemu.emulation.input.HomeButton.press(0, delayMs = 300)
                        },
                        onShowNfcTagDialog = {
                            showNfcTagDialog = true
                            closeDrawer()
                        },
                    )
                }
            }
        },
    ) {
        EmulationSurfaces(
            viewModel = viewModel,
            isEmulationInitialized = isEmulationInitialized,
            isPadStreaming = isPadStreaming,
            padDisplay = padDisplay,
        )

        InputOverlaySurface(
            isVisible = isInputOverlayVisible,
            inputOverlaySettings = inputOverlaySettings,
            inputMode = inputOverlayInputMode,
            onEditFinished = { viewModel.saveInputOverlayRectangles(it) },
        )

        if (inputOverlayInputMode != DEFAULT) {
            EditInputsLayout(
                inputMode = inputOverlayInputMode,
                onFinishClick = {
                    snackbarHostState.showMessage(scope, tr("Exited input edit mode"))
                    inputOverlayInputMode = DEFAULT
                },
                onMoveClick = {
                    snackbarHostState.showMessage(scope, tr("Edit input positions"))
                    inputOverlayInputMode = EDIT_POSITION
                },
                onResizeClick = {
                    snackbarHostState.showMessage(scope, tr("Edit input size"))
                    inputOverlayInputMode = EDIT_SIZE
                },
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (gamePadPosition == GamePadPosition.STREAM_OUT && !isPadStreaming && isEmulationInitialized) {
            info.cemu.cemu.gccstream.StreamOutWaitingBanner(Modifier.align(Alignment.TopCenter))
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        )
    }

    emulationError?.let {
        EmulationErrorDialog(it, onQuit)
    }

    if (!isEmulationInitialized) {
        EmulationLoadingDialog()
    }

    if (showQuitConfirmationDialog) {
        EmulationQuitConfirmationDialog(
            onQuit = onQuit,
            onDismiss = { showQuitConfirmationDialog = false },
        )
    }

    if (showEmulatedUSBDevices) {
        EmulatedUSBDevicesDialog(
            onDismiss = { showEmulatedUSBDevices = false },
        )
    }

    // CemuDS-gcc: Emulated devices > Wii U GamePad, reachable during the game.
    if (showGamePadSettings) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showGamePadSettings = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            androidx.compose.material3.Surface(modifier = Modifier.fillMaxSize()) {
                info.cemu.cemu.settings.general.GamePadSettingsScreen(
                    navigateBack = { showGamePadSettings = false },
                )
            }
        }
    }

    // CemuDS-gcc: the players' controllers during the game. Not a dialog: the buttons pressed to
    // be assigned have to reach the activity.
    if (showControllers) {
        var player by remember { mutableStateOf<Int?>(null) }
        BackHandler { if (player != null) player = null else showControllers = false }
        androidx.compose.material3.Surface(modifier = Modifier.fillMaxSize()) {
            val index = player
            if (index == null) {
                info.cemu.cemu.settings.ControlsScreen(
                    goToControllerSettings = { player = it },
                    goToInputSettings = null,
                    navigateBack = { showControllers = false },
                )
            } else {
                info.cemu.cemu.settings.input.controller.ControllerInputSettingsScreen(
                    navigateBack = { player = null },
                    controllerIndex = index,
                )
            }
        }
    }

    fun scanNfcTag(scan: suspend () -> Int) {
        scope.launch {
            nfcTouchTagErrorMessage(scan())?.let { snackbarHostState.showMessage(scope, it) }
        }
    }

    if (isEmulationInitialized) {
        PhysicalNfcTagReader { tag, data -> scanNfcTag { touchPhysicalNfcTag(tag.id, data) } }
    }

    if (showNfcTagDialog) {
        NfcTagDialog(
            onTagSelected = { tag -> scanNfcTag { touchNfcTag(tag) } },
            onImport = { uri -> scanNfcTag { importAndTouchNfcTag(context, uri) } },
            onDismiss = { showNfcTagDialog = false },
        )
    }

    EmulationTextInputDialog()
}

@Composable
private fun EditInputsLayout(
    inputMode: InputOverlaySurfaceView.InputMode,
    onFinishClick: () -> Unit,
    onMoveClick: () -> Unit,
    onResizeClick: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Button(onClick = onFinishClick) { Text(tr("Done")) }

            Row(
                modifier = Modifier
                    .wrapContentSize()
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(36.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledIconButton(enabled = inputMode != EDIT_POSITION, onClick = onMoveClick) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_move),
                        contentDescription = tr("Move")
                    )
                }

                FilledIconButton(enabled = inputMode != EDIT_SIZE, onClick = onResizeClick) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_resize),
                        contentDescription = tr("Resize"),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmulationSideMenuContent(
    sideMenuState: SideMenuState,
    hasSecondScreen: Boolean,
    areBothScreensShown: Boolean,
    isMenuClosed: Boolean,
    isPadStreamed: Boolean,
    canScalePad: Boolean,
    onPadScalingChange: (Int) -> Unit,
    canCentreMotion: Boolean,
    hasMotionCentre: Boolean,
    onSetMotionCentre: () -> Unit,
    onClearMotionCentre: () -> Unit,
    updateState: (SideMenuState) -> Unit,
    onShowEmulatedUSBDevices: () -> Unit,
    onShowControllers: () -> Unit,
    onShowGamePadSettings: () -> Unit,
    onWiiUHome: () -> Unit,
    onShowNfcTagDialog: () -> Unit,
    onEditInputOverlay: () -> Unit,
    onResetInputOverlay: () -> Unit,
    onQuit: () -> Unit,
) {
    val padScaling = if (isPadStreamed) sideMenuState.streamScaling else sideMenuState.padScaling
    // The menu always opens on its first page.
    var isScalingOpen by remember(isMenuClosed) { mutableStateOf(false) }
    if (isScalingOpen && canScalePad) {
        PadScalingItems(padScaling, isPadStreamed, onPadScalingChange, onBack = { isScalingOpen = false })
        return
    }

    val gameView by GameView.choice.collectAsState()
    val splitPlayers by GameView.players.collectAsState()
    var isGameViewOpen by remember(isMenuClosed) { mutableStateOf(false) }
    if (isGameViewOpen) {
        GameViewItems(gameView, splitPlayers, isPadStreamed, onBack = { isGameViewOpen = false })
        return
    }

    // Greyed out: Cemu has no Wii U Home menu to open.
    TextButtonItem(
        label = tr("Wii U Home button") + " (" + tr("not in Cemu") + ")",
        onClick = onWiiUHome,
        enabled = false,
    )

    MenuDivider()

    // Screens
    if (hasSecondScreen) CheckboxItem(
        label = tr("GamePad on the second screen"),
        checked = sideMenuState.isSecondScreenUsed,
        // Turned off, the TV has the whole main screen; "Show PAD" can still split it.
        onCheckedChange = { updateState(sideMenuState.copy(isSecondScreenUsed = it, isPadVisible = false)) },
    )

    // CemuDS-gcc: these only make sense when a single screen is there for the TV and the GamePad.
    if (!areBothScreensShown) {
        CheckboxItem(
            label = tr("Replace TV with PAD (or double tap with two fingers)"),
            checked = sideMenuState.isTVReplacedWithPad,
            onCheckedChange = { updateState(sideMenuState.copy(isTVReplacedWithPad = it)) },
        )

        CheckboxItem(
            label = tr("Show PAD"),
            checked = sideMenuState.isPadVisible,
            onCheckedChange = { updateState(sideMenuState.copy(isPadVisible = it)) },
        )
    }

    if (areBothScreensShown || sideMenuState.isPadVisible) CheckboxItem(
        label = tr("Swap screens (or double tap with two fingers)"),
        checked = sideMenuState.areScreensSwapped,
        onCheckedChange = { updateState(sideMenuState.copy(areScreensSwapped = it)) },
    )

    TextButtonItem(
        label = tr("Game screen") + " : " + (if (gameView.isAutomatic) tr("Automatic") else streamViewToString(gameView.shown(splitPlayers))) + "  ›",
        onClick = { isGameViewOpen = true },
    )

    if (canScalePad) TextButtonItem(
        label = tr("GamePad screen") + " : " + padScalingToString(padScaling) + "  ›",
        onClick = { isScalingOpen = true },
    )

    MenuDivider()

    // Controls
    // On one line, so that "Exit" stays on the screen.
    Row(modifier = Modifier.fillMaxWidth()) {
        TextButtonItem(
            label = tr("Controls"),
            onClick = onShowControllers,
            modifier = Modifier.weight(1f),
        )

        TextButtonItem(
            label = tr("Wii U GamePad"),
            onClick = onShowGamePadSettings,
            modifier = Modifier,
        )
    }

    // On one line, so that "Exit" stays on the screen.
    Row(modifier = Modifier.fillMaxWidth()) {
        TextButtonItem(
            label = tr("Emulated USB Devices"),
            onClick = onShowEmulatedUSBDevices,
            modifier = Modifier.weight(1f),
        )

        TextButtonItem(
            label = "Amiibo",
            onClick = onShowNfcTagDialog,
            modifier = Modifier,
        )
    }

    if (canCentreMotion) {
        // On one line, so that "Exit" stays on the screen.
        Row(modifier = Modifier.fillMaxWidth()) {
            TextButtonItem(
                label = tr("Motion: centre here"),
                onClick = onSetMotionCentre,
                modifier = Modifier.weight(1f),
            )

            if (hasMotionCentre) TextButtonItem(
                label = tr("Undo"),
                onClick = onClearMotionCentre,
                modifier = Modifier,
            )
        }

        MotionSensitivityItem()
    }

    MenuDivider()

    // Input overlay

    CheckboxItem(
        label = tr("Show input overlay"),
        checked = sideMenuState.isInputOverlayVisible,
        onCheckedChange = { updateState(sideMenuState.copy(isInputOverlayVisible = it)) },
    )

    if (sideMenuState.isInputOverlayVisible) {
        TextButtonItem(
            label = tr("Edit inputs"),
            onClick = onEditInputOverlay,
        )

        TextButtonItem(
            label = tr("Reset input overlay"),
            onClick = onResetInputOverlay,
        )
    }

    MenuDivider()

    TextButtonItem(
        label = tr("Exit"),
        onClick = onQuit,
    )
}

/** CemuDS-gcc: the menu's page about how the GamePad's image fills its screen. */
@Composable
private fun PadScalingItems(scaling: Int, isStreamed: Boolean, onChange: (Int) -> Unit, onBack: () -> Unit) {
    TextButtonItem(label = "‹  " + tr("GamePad screen"), onClick = onBack)
    MenuDivider()
    PAD_SCALINGS.forEach { choice ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onChange(choice) }
                .padding(horizontal = 8.dp)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(text = padScalingToString(choice), fontSize = 16.sp)
                Text(
                    text = when (choice) {
                        FullscreenScaling.STRETCH -> tr("Fills the screen, but distorts the image")
                        FullscreenScaling.ZOOM -> tr("Fills the screen, but cuts the edges")
                        else -> tr("The whole image, not distorted")
                    },
                    fontSize = 13.sp,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    modifier = Modifier.alpha(0.7f),
                )
            }
            androidx.compose.material3.RadioButton(selected = choice == scaling, onClick = null)
        }
    }
    if (isStreamed) {
        MenuDivider()
        Text(
            text = tr("On the device that receives the GamePad"),
            fontSize = 13.sp,
            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
            modifier = Modifier.padding(8.dp).alpha(0.7f),
        )
    }
}

/** CemuDS-gcc: the menu's page about the part of the TV this console shows. It stays open, to try them. */
@Composable
private fun GameViewItems(current: GameView.Choice, players: SplitPlayers, isPadStreamed: Boolean, onBack: () -> Unit) {
    val shown = current.shown(players)

    @Composable
    fun Option(label: String, isChosen: Boolean, modifier: Modifier, onPick: () -> Unit) {
        val padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)
        if (isChosen) androidx.compose.material3.Button(onPick, modifier, contentPadding = padding) { Text(label, maxLines = 1) }
        else androidx.compose.material3.OutlinedButton(onPick, modifier, contentPadding = padding) { Text(label, maxLines = 1) }
    }

    @Composable
    fun Line(vararg views: StreamView) = Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        views.forEach { view ->
            Option(streamViewToString(view), !current.isAutomatic && view == shown, Modifier.weight(1f)) { GameView.set(current.with(view)) }
        }
    }

    @Composable
    fun Hint(text: String) = Text(
        text = text,
        fontSize = 13.sp,
        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
        modifier = Modifier.widthIn(max = 340.dp).padding(horizontal = 8.dp, vertical = 2.dp).alpha(0.7f),
    )

    @Composable
    fun Title(text: String) = Text(text, fontSize = 16.sp, modifier = Modifier.padding(start = 8.dp, top = 6.dp))

    TextButtonItem(label = "‹  " + tr("Game screen"), onClick = onBack)
    MenuDivider()
    Line(StreamView.FULL)
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Option(
            tr("Automatic") + "  ·  " + tr("Players: {0}", players.all.size) + "  ·  " + streamViewToString(shown),
            current.isAutomatic,
            Modifier.weight(1f),
        ) { GameView.set(current.automatic()) }
    }
    if (current.isAutomatic) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Option(tr("2 players: top / bottom"), !current.isSideBySide, Modifier.weight(1f)) {
                GameView.set(current.copy(isSideBySide = false))
            }
            Option(tr("2 players: left / right"), current.isSideBySide, Modifier.weight(1f)) {
                GameView.set(current.copy(isSideBySide = true))
            }
        }
    }
    Title(tr("Split screen, 3 or 4 players"))
    Line(StreamView.TOP_LEFT, StreamView.TOP_RIGHT)
    Line(StreamView.BOTTOM_LEFT, StreamView.BOTTOM_RIGHT)
    Title(tr("Split screen, 2 players"))
    Line(StreamView.TOP, StreamView.BOTTOM)
    Line(StreamView.LEFT, StreamView.RIGHT)
    if (shown.isHalf) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Option(tr("Black bars"), !current.zoom, Modifier.weight(1f)) { GameView.set(current.copy(zoom = false)) }
            Option(tr("Zoom"), current.zoom, Modifier.weight(1f)) { GameView.set(current.copy(zoom = true)) }
        }
    }
    MenuDivider()
    if (current.isAutomatic) {
        Hint(tr("The devices show their player's part. Here: the whole screen, or your part with a three-finger double tap"))
    } else {
        Hint(tr("Double tap with three fingers: the whole screen, or back to this part"))
        if (isPadStreamed) Hint(tr("The other devices keep their own view"))
    }
}

/** CemuDS-gcc: changed without leaving the menu, to try several values. */
@Composable
private fun MotionSensitivityItem() {
    var sensitivity by remember { mutableStateOf(GyroCentre.sensitivity(GyroCentre.Source.CONSOLE)) }

    @Composable
    fun Step(sign: String, change: Int) = Text(
        text = sign,
        modifier = Modifier
            .clickable {
                GyroCentre.setSensitivity(GyroCentre.Source.CONSOLE, sensitivity + change)
                sensitivity = GyroCentre.sensitivity(GyroCentre.Source.CONSOLE)
                NativeInput.resetDeviceMotion()
            }
            .padding(horizontal = 16.dp)
            .heightIn(min = 38.dp)
            .wrapContentHeight(align = Alignment.CenterVertically),
        fontSize = 20.sp,
    )

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = tr("Motion sensitivity: {0}%", sensitivity),
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .weight(1f),
            fontSize = 16.sp,
        )
        Step("−", -GyroCentre.SENSITIVITY_STEP)
        Step("+", GyroCentre.SENSITIVITY_STEP)
    }
}

@Composable
private fun MenuDivider() {
    androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
}

@Composable
private fun CheckboxItem(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.6f)
            .clickable(enabled) { onCheckedChange(!checked) }
            // CemuDS-gcc: as airy as the whole menu fits without scrolling.
            .padding(horizontal = 8.dp, vertical = 0.dp)
            .heightIn(min = 38.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier
                .padding(end = 8.dp)
                .weight(1f),
            fontSize = 16.sp,
        )

        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 0.dp,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
            )
        }
    }
}

@Composable
private fun TextButtonItem(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    Text(
        text = label,
        modifier = modifier
            .alpha(if (enabled) 1f else 0.6f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 0.dp)
            .heightIn(min = 38.dp)
            .wrapContentHeight(align = Alignment.CenterVertically),
        fontSize = 16.sp,
    )
}

@Composable
private fun EmulationSurfaces(
    viewModel: EmulationViewModel,
    isEmulationInitialized: Boolean,
    isPadStreaming: Boolean,
    padDisplay: Display?,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val sideMenuState by viewModel.sideMenuState.collectAsState()
    val gamePadPosition by viewModel.gamePadPosition.collectAsState()
    val mainSurfaceDimensions by viewModel.mainSurfaceDimensions.collectAsState()
    val padSurfaceDimensions by viewModel.padSurfaceDimensions.collectAsState()

    val currentGamePadPosition = gamePadPosition ?: return
    val lifecycleOwner = LocalLifecycleOwner.current

    // CemuDS-gcc: while the GamePad screen is streamed to another device, it is not shown here.
    // With a second screen it is always shown, on that screen.
    val isPadVisibleEffective = (sideMenuState.isPadVisible || padDisplay != null) && isEmulationInitialized &&
        !isPadStreaming && gamePadPosition != GamePadPosition.STREAM_OUT
    val usePadPresentation =
        isPadVisibleEffective && padDisplay != null

    val mainTouchListener = remember { CanvasOnTouchListener() }
    val padTouchListener = remember { CanvasOnTouchListener() }
    val padPresentationTouchListener = remember { CanvasOnTouchListener() }

    // CemuDS-gcc: a touch is always measured in the surface the finger is on. The core
    // (VPADController) finds where the image sits in that window - TV window for the main
    // surface, GamePad window for the other - whichever screen it shows. Measuring the main
    // surface in the GamePad window's size, as when screens were swapped, shifted every touch
    // on the top screen (the GamePad image is letterboxed differently there).
    val isMainTargetingTV = true
    val mainTargetDimensions = mainSurfaceDimensions

    val isPadTargetingTV = false
    val padTargetDimensions = padSurfaceDimensions

    LaunchedEffect(isPadTargetingTV, padTargetDimensions) {
        padPresentationTouchListener.updateConfiguration(
            isTv = isPadTargetingTV,
            surfaceWidth = padTargetDimensions.width,
            surfaceHeight = padTargetDimensions.height,
        )
    }

    DisposableEffect(activity, lifecycleOwner, padDisplay, usePadPresentation) {
        val activityNonNull = activity ?: return@DisposableEffect onDispose {}
        if (!usePadPresentation) {
            return@DisposableEffect onDispose {}
        }
        val padDisplayNonNull = padDisplay ?: return@DisposableEffect onDispose {}

        var padPresentation: PadPresentation? = null
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    padPresentation = PadPresentation(
                        context = activityNonNull,
                        display = padDisplayNonNull,
                        holderCallback = viewModel.padHolderCallback,
                        touchListener = padPresentationTouchListener,
                    ).apply { show() }
                }

                Lifecycle.Event.ON_STOP -> {
                    padPresentation?.dismiss()
                    padPresentation = null
                }

                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            padPresentation?.dismiss()
        }
    }

    LinearLayout(currentGamePadPosition) { itemModifier ->
        EmulationSurface(
            modifier = itemModifier,
            holderCallback = viewModel.mainHolderCallback,
            touchListener = mainTouchListener,
            touchIsTv = isMainTargetingTV,
            touchSurfaceWidth = mainTargetDimensions.width,
            touchSurfaceHeight = mainTargetDimensions.height,
            afterInit = { viewModel.initializeEmulation() },
        )

        if (isPadVisibleEffective && !usePadPresentation) {
            EmulationSurface(
                modifier = itemModifier,
                holderCallback = viewModel.padHolderCallback,
                touchListener = padTouchListener,
                touchIsTv = isPadTargetingTV,
                touchSurfaceWidth = padTargetDimensions.width,
                touchSurfaceHeight = padTargetDimensions.height,
            )
        }
    }
}

@Composable
private fun LinearLayout(
    gamePadPosition: GamePadPosition,
    content: @Composable (itemModifier: Modifier) -> Unit,
) {
    if (gamePadPosition.isVertical()) {
        val arrangement =
            if (gamePadPosition.appearsAfterTV()) Arrangement.Top else Arrangement.Bottom

        Column(
            modifier = Modifier.fillMaxSize(), verticalArrangement = arrangement
        ) {
            content(Modifier.weight(1f))
        }
    } else {
        val arrangement =
            if (gamePadPosition.appearsAfterTV()) Arrangement.Start else Arrangement.End

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = arrangement,
            ) {
                content(Modifier.weight(1f))
            }
        }
    }
}

@Composable
@SuppressLint("ClickableViewAccessibility")
private fun EmulationSurface(
    modifier: Modifier,
    holderCallback: SurfaceHolder.Callback,
    touchListener: CanvasOnTouchListener,
    touchIsTv: Boolean,
    touchSurfaceWidth: Int,
    touchSurfaceHeight: Int,
    afterInit: () -> Unit = {}
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceView(context).apply {
                var firstChange = true

                setOnTouchListener(touchListener)

                holder.addCallback(holderCallback)

                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceChanged(
                        holder: SurfaceHolder, format: Int, width: Int, height: Int
                    ) {
                        if (firstChange) {
                            afterInit()
                            firstChange = false
                        }
                    }

                    override fun surfaceCreated(holder: SurfaceHolder) {}

                    override fun surfaceDestroyed(holder: SurfaceHolder) {}
                })
            }
        },
        update = {
            touchListener.updateConfiguration(
                isTv = touchIsTv,
                surfaceWidth = touchSurfaceWidth,
                surfaceHeight = touchSurfaceHeight,
            )
        },
    )
}

@Composable
private fun rememberPadDisplay(activity: Activity): Display? {
    val displayManager =
        remember(activity) { activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager }
    var padDisplay by remember { mutableStateOf<Display?>(null) }

    fun updatePadDisplay() {
        padDisplay =
            if ((activity.display?.displayId ?: Display.DEFAULT_DISPLAY) == Display.DEFAULT_DISPLAY) {
                DisplayUtils.getExternalDisplay(activity)
            } else {
                DisplayUtils.getInternalDisplay(activity)
            }
    }

    DisposableEffect(displayManager, activity) {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = updatePadDisplay()
            override fun onDisplayRemoved(displayId: Int) = updatePadDisplay()
            override fun onDisplayChanged(displayId: Int) = updatePadDisplay()
        }

        updatePadDisplay()
        displayManager.registerDisplayListener(listener, null)
        onDispose { displayManager.unregisterDisplayListener(listener) }
    }

    return padDisplay
}

@Composable
private fun EmulationQuitConfirmationDialog(onQuit: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        title = { Text(tr("Exit confirmation")) },
        text = { Text(tr("Are you sure you want to exit?")) },
        confirmButton = { TextButton(onClick = onQuit) { Text(tr("Yes")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("No")) } },
        onDismissRequest = onDismiss,
    )
}

@Composable
private fun EmulationLoadingDialog() {
    AlertDialog(
        title = { Text(tr("Initializing emulation")) },
        text = { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) },
        confirmButton = {},
        onDismissRequest = {},
    )
}

@Composable
private fun EmulationErrorDialog(error: NativeError, onQuit: () -> Unit) {
    val errorMessage = remember(error) {
        when (error) {
            is NativeError.SystemInitializationError -> tr("Failed to initialize")

            is NativeError.RendererInitializationError ->
                tr("Failed creating renderer: {0}", error.message)

            is NativeError.SurfaceCreationError -> tr("Failed creating surface: {0}", error.message)

            NativeError.GameFilesNotFoundError -> tr("Unable to launch game because the base files were not found.")
            NativeError.NoDiscKeysError -> tr("Could not decrypt title. Make sure that keys.txt contains the correct disc key for this title.")
            NativeError.NoTitleTikError -> tr("Could not decrypt title because title.tik is missing.")
            is NativeError.UnknownTilePrepareError ->
                tr("Unable to launch game\nPath: {0}", error.launchPath)

            NativeError.LaunchingTitleError -> tr("Failed to launch title")
        }
    }
    AlertDialog(
        title = { Text(tr("Error")) },
        text = { Text(errorMessage) },
        confirmButton = { TextButton(onClick = onQuit) { Text(tr("Quit")) } },
        onDismissRequest = {},
    )
}
