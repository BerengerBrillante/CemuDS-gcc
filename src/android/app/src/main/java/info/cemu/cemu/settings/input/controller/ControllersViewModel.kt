package info.cemu.cemu.settings.input.controller

import info.cemu.cemu.common.input.AutoControllerType
import info.cemu.cemu.common.input.GccVirtualPads
import info.cemu.cemu.common.input.MotorsAndMotion
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import info.cemu.cemu.common.android.inputdevice.hasMotion
import info.cemu.cemu.common.android.inputdevice.hasRumble
import info.cemu.cemu.common.android.inputdevice.listGameControllers
import info.cemu.cemu.common.android.inputdevice.toControllerInfo
import info.cemu.cemu.nativeinterface.NativeInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ButtonInfo(
    val name: String,
    val id: Int,
)

data class InputController(
    val id: Int,
    val name: String,
    val descriptor: String,
    val hasMotion: Boolean,
    val hasRumble: Boolean,
    val usesConsoleMotor: Boolean,
)

data class ActiveController(
    val controller: InputController,
    val settings: NativeInput.ControllerSettings
)

class ControllersViewModel(val controllerIndex: Int) : ViewModel() {
    private var _controllerType = MutableStateFlow(NativeInput.getControllerType(controllerIndex))
    val controllerType = _controllerType.asStateFlow()

    private val _controls = MutableStateFlow<Map<Int, String>>(emptyMap())
    val controls = _controls.asStateFlow()

    private val _controllers = MutableStateFlow<List<InputController>>(emptyList())
    val controllers = _controllers.asStateFlow()

    private val _buttonToBind = MutableStateFlow<ButtonInfo?>(null)
    val buttonToBind = _buttonToBind.asStateFlow()

    fun setButtonToBind(buttonInfo: ButtonInfo) {
        _buttonToBind.value = buttonInfo
    }

    fun clearButtonToBind() {
        _buttonToBind.value = null
    }

    /** CemuDS-gcc: what the user chose on this page stays chosen when the list is read again. */
    private var chosen: String? = null

    private var controllersCount = NativeInput.ControllerCount(0, 0)

    private fun getControllerMapping(buttonId: Int) =
        buttonId to NativeInput.getControllerMapping(controllerIndex, buttonId)

    private val _isAutoType = MutableStateFlow(AutoControllerType.isAuto(controllerIndex))
    val isAutoType = _isAutoType.asStateFlow()

    /** CemuDS-gcc: [AUTO_TYPE] follows the controller; any other choice is the user's, and stays. */
    fun chooseType(choice: Int) {
        stopAuto(choice == AUTO_TYPE)
        if (choice != AUTO_TYPE) return setControllerType(choice)
        setControllerType(AutoControllerType.startType(controllerIndex, _activeController.value?.controller?.name))
        if (AutoControllerType.applyHold(controllerIndex)) save()
    }

    /** The user decided something themself: nothing changes on its own any more, unless [isAuto]. */
    fun stopAuto(isAuto: Boolean = false) {
        AutoControllerType.setAuto(controllerIndex, isAuto)
        _isAutoType.value = isAuto
    }

    fun setControllerType(controllerType: Int) {
        if (!isControllerTypeAllowed(controllerType) || _controllerType.value == controllerType)
            return
        if (needsPlace(controllerType)) {
            NativeInput.setControllerType(playerToFree() ?: return, NativeInput.EmulatedControllerType.DISABLED)
        }
        _controllerType.value = controllerType
        NativeInput.setControllerType(controllerIndex, controllerType)
        refreshControllerData()
        // CemuDS-gcc: the new type starts without any button: the player's controller gets them at once.
        if (controllerType != NativeInput.EmulatedControllerType.DISABLED) {
            if (_activeController.value == null) refreshAvailableControllers()
            _activeController.value?.controller?.let(::assign)
        }
        GccVirtualPads.updateMotionPlayer()
        save()
        info.cemu.cemu.emulation.input.ControllerMotionHandler.onAssignmentsChanged()
    }

    /** CemuDS-gcc: another controller for this player, with all its buttons. */
    fun chooseController(controller: InputController) {
        if (controller == _activeController.value?.controller && _controls.value.isNotEmpty()) return
        assign(controller)
        GccVirtualPads.updateMotionPlayer()
        save()
        info.cemu.cemu.emulation.input.ControllerMotionHandler.onAssignmentsChanged()
    }

    private fun assign(controller: InputController) {
        chosen = controller.descriptor
        mapAllInputs(controller)
        MotorsAndMotion.reapply(controllerIndex, controller.descriptor, controller.name)
        setActiveController(controller)
    }

    fun mapKeyEvent(keyEvent: KeyEvent, buttonId: Int) {
        InputMapper.mapKeyEventToMappingId(controllerIndex, buttonId, keyEvent)
        _controls.value += getControllerMapping(buttonId)
    }

    fun refreshAvailableControllers(): Boolean {
        val gameControllers = listGameControllers()
        // CemuDS-gcc: the GCC pads get their default mapping here too, not only in a game.
        info.cemu.cemu.common.input.PlayerProfiles.update(gameControllers)
        GccVirtualPads.bindPlayers(gameControllers)
        _controllerType.value = NativeInput.getControllerType(controllerIndex)
        _isAutoType.value = AutoControllerType.isAuto(controllerIndex)
        refreshControllerData()

        val inputControllers = gameControllers.map {
            InputController(
                id = it.id,
                name = GccVirtualPads.nameOf(it),
                descriptor = GccVirtualPads.stableDescriptor(it),
                hasMotion = it.hasMotion(),
                hasRumble = it.hasRumble(),
                usesConsoleMotor = !it.hasRumble() && info.cemu.cemu.emulation.input.Rumble.isConsole(it),
            )
        }
        // CemuDS-gcc: the controller this player already uses, else their GCC pad (Virtual-Pn). Else
        // the first controller, but not while Gaming Control Center runs: it holds the real ones.
        val used = _controls.value.values
        val hasGccPads = inputControllers.any { GccVirtualPads.playerOf(it.name) != null }
        setActiveController(
            inputControllers.firstOrNull { it.descriptor == chosen }
                ?: inputControllers.firstOrNull { c -> used.any { it.startsWith("${c.name}: ") } }
                ?: inputControllers.firstOrNull { GccVirtualPads.playerOf(it.name) == controllerIndex }
                ?: inputControllers.firstOrNull().takeIf { !hasGccPads }
        )
        _controllers.value = inputControllers

        NativeInput.setControllers(info.cemu.cemu.gccstream.StreamPads.allControllerInfos())

        return gameControllers.isNotEmpty()
    }

    fun mapAllInputs(controller: InputController) {
        val oldControls = _controls.value
        _controls.value = emptyMap()
        oldControls.keys.forEach { NativeInput.clearControllerMapping(controllerIndex, it) }

        InputMapper.mapAllInputs(controller.descriptor, controller.name, controllerIndex)

        val buttons = getNativeButtonsForControllerType(controllerType.value)
        buttons.forEach { _controls.value += getControllerMapping(it.nativeKeyCode) }
    }

    fun tryMapMotionEvent(motionEvent: MotionEvent, buttonId: Int): Boolean {
        if (InputMapper.tryMapMotionEventToMappingId(controllerIndex, buttonId, motionEvent)) {
            _controls.value += getControllerMapping(buttonId)
            return true
        }
        return false
    }

    fun clearButtonMapping(buttonId: Int) {
        _controls.value -= buttonId
        NativeInput.clearControllerMapping(controllerIndex, buttonId)
    }

    private fun refreshControllerData() {
        controllersCount = NativeInput.getControllersCount()
        _controls.value = NativeInput.getControllerMappings(controllerIndex)
    }

    fun isControllerTypeAllowed(controllerType: Int): Boolean {
        if (controllerType == NativeInput.EmulatedControllerType.DISABLED) {
            return true
        }

        val currentControllerType = this.controllerType.value

        if (controllerType == NativeInput.EmulatedControllerType.VPAD) {
            return currentControllerType == NativeInput.EmulatedControllerType.VPAD || controllersCount.vpadCount < NativeInput.MAX_VPAD_CONTROLLERS
        }

        return !needsPlace(controllerType) || playerToFree() != null
    }

    /** CemuDS-gcc: every place is taken, often by players who have no controller at all. */
    private fun needsPlace(controllerType: Int): Boolean {
        fun isWPAD(type: Int) = type != NativeInput.EmulatedControllerType.VPAD &&
            type != NativeInput.EmulatedControllerType.DISABLED
        return isWPAD(controllerType) && !isWPAD(this.controllerType.value) &&
            controllersCount.wpadCount >= NativeInput.MAX_WPAD_CONTROLLERS
    }

    private fun playerToFree(): Int? {
        val connected = _controllers.value.map { "${it.name}: " }
        return AutoControllerType.placeToFree(
            controllerIndex,
            (0 until NativeInput.MAX_CONTROLLERS).map(NativeInput::getControllerType),
        ) { player ->
            NativeInput.getControllerMappings(player).values.any { used -> connected.any(used::startsWith) }
        }
    }

    private val _activeController = MutableStateFlow<ActiveController?>(null)
    val activeController = _activeController.asStateFlow()

    fun setActiveController(controller: InputController?) {
        if (controller == null) {
            _activeController.value = null
            return
        }

        val settings = NativeInput.getControllerSettings(
            controllerIndex,
            controller.descriptor,
            controller.name
        ) ?: NativeInput.ControllerSettings()
        _activeController.value = ActiveController(controller, settings)
    }

    fun setControllerSettings(
        controller: InputController,
        settings: NativeInput.ControllerSettings
    ) {
        NativeInput.setControllerSettings(
            controllerIndex,
            controller.descriptor,
            controller.name,
            settings
        )
        _activeController.value = _activeController.value?.copy(settings = settings)
    }

    /** CemuDS-gcc: the motor and the motion of the player's controller. */
    fun setControllerOn(controller: InputController, isOn: Boolean) {
        MotorsAndMotion.setController(controllerIndex, controller.descriptor, controller.name, isOn)
        setActiveController(controller)
        save()
        info.cemu.cemu.emulation.input.ControllerMotionHandler.onAssignmentsChanged()
    }

    fun setConsoleOn(isOn: Boolean, automatic: Boolean) {
        MotorsAndMotion.setConsole(isOn, automatic)
        info.cemu.cemu.emulation.input.ControllerMotionHandler.onAssignmentsChanged()
    }

    fun save() {
        NativeInput.saveInputs()
    }

    init {
        refreshControllerData()
    }

    companion object {
        /** Not a type of Cemu's. */
        const val AUTO_TYPE = -100
        val CONTROLLER_INDEX_KEY = object : CreationExtras.Key<Int> {}
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ControllersViewModel(
                    this[CONTROLLER_INDEX_KEY] as Int
                )
            }
        }
    }
}