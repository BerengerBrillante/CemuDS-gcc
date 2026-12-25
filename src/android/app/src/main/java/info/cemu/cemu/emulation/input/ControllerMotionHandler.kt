package info.cemu.cemu.emulation.input

import android.util.Log
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.input.InputManager
import android.os.Build
import android.view.InputDevice
import info.cemu.cemu.common.android.inputdevice.listGameControllers
import info.cemu.cemu.common.input.GccVirtualPads
import info.cemu.cemu.common.input.InputDeviceListener
import info.cemu.cemu.common.input.MotorsAndMotion
import info.cemu.cemu.gccstream.GyroCentre
import info.cemu.cemu.nativeinterface.NativeInput
import kotlin.math.sqrt

class ControllerMotionHandler(private val context: Context) {
    private val inputManager
        get() = context.getSystemService(Context.INPUT_SERVICE) as InputManager?

    private inner class ControllerSensorEventListener(
        private val deviceDescriptor: String,
        inputDevice: InputDevice,
    ) : SensorEventListener {
        val deviceId = inputDevice.id

        // CemuDS-gcc: only Virtual-P1 can repeat the console's motion, for the player who holds it.
        private val isConsolePlayer = GccVirtualPads.playerOf(inputDevice.name) == 0 && NativeInput.getDeviceControllerIndex() == 0
        private val realWiimote = RealWiimote(deviceDescriptor, GccVirtualPads.nameOf(inputDevice))
        private val wheel = GyroCentre.Wheel()
        private val isConsoleOff = MotorsAndMotion.consoleChoice() == false
        private var isActive = false
        private var hasAccelData = false
        private var hasGyroData = false
        private var accelsWithoutGyro = 0
        private var gyroValues: FloatArray = arrayOf(0.0f, 0.0f, 0.0f).toFloatArray()
        private var accelValues: FloatArray = arrayOf(0.0f, 0.0f, 0.0f).toFloatArray()

        private val sensorManager: SensorManager?
        private val accelerometer: Sensor?
        private val gyroscope: Sensor?

        init {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                sensorManager = inputDevice.sensorManager
                accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            } else {
                sensorManager = null
                accelerometer = null
                gyroscope = null
            }
        }

        fun register() {
            if (isActive) {
                return
            }

            isActive = true

            if (sensorManager == null || gyroscope == null || accelerometer == null) {
                return
            }

            if (isConsolePlayer) gccSource.start()
            sensorManager.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME)
            sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
        }

        fun unregister() {
            if (!isActive) {
                return
            }

            isActive = false

            if (sensorManager == null || gyroscope == null || accelerometer == null) {
                return
            }

            sensorManager.unregisterListener(this)
            if (isConsolePlayer) gccSource.stop()
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}


        override fun onSensorChanged(event: SensorEvent) {
            val values = event.values

            if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
                gyroValues = values
                hasGyroData = true
                accelsWithoutGyro = 0
                realWiimote.onGyro(values[0], values[1], values[2])
            } else if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                accelValues = values
                hasAccelData = true
                realWiimote.onAccel(values[0], values[1], values[2])
                if (isConsolePlayer && realWiimote.isTiltedWithoutGyro) gccSource.onTiltWithoutGyro()
                // A controller without a gyro (a real Wii Remote) may never say so: its tilt still counts.
                if (++accelsWithoutGyro > MAX_ACCELS_WITHOUT_GYRO) hasGyroData = true
            }

            if (hasAccelData && hasGyroData) {
                hasAccelData = false
                hasGyroData = false
                if (isConsolePlayer) {
                    gccSource.onPad(
                        sqrt(gyroValues[0] * gyroValues[0] + gyroValues[1] * gyroValues[1] + gyroValues[2] * gyroValues[2])
                    )
                }
                // The console's motion is switched off: not through the pad that repeats it either.
                if (isConsolePlayer && isConsoleOff && gccSource.isRepeatingConsole) return
                val m = floatArrayOf(
                    gyroValues[0],
                    gyroValues[1],
                    gyroValues[2],
                    accelValues[0] / SensorManager.GRAVITY_EARTH,
                    accelValues[1] / SensorManager.GRAVITY_EARTH,
                    accelValues[2] / SensorManager.GRAVITY_EARTH,
                )
                GyroCentre.applyToController(
                    MotorsAndMotion.sensitivity(deviceDescriptor), wheel, m, NativeInput::usesWheelMotion,
                )
                NativeInput.onControllerMotion(deviceDescriptor, event.timestamp, m[0], m[1], m[2], m[3], m[4], m[5])
            }
        }
    }

    companion object {
        private const val MAX_ACCELS_WITHOUT_GYRO = 20

        internal val gccSource = MotionSourcePicker { isConsole ->
            Log.i("MotionSource", if (isConsole) "the console" else "the controller")
            NativeInput.setDeviceMotionPreferred(isConsole)
        }

        private var registered: ControllerMotionHandler? = null

        /** A player got another controller or type while the game runs: listen to the right ones. */
        fun onAssignmentsChanged() {
            registered?.run {
                listeners.values.forEach { it.unregister() }
                listeners.clear()
                refreshControllers()
            }
        }
    }

    private val listeners = mutableMapOf<String, ControllerSensorEventListener>()

    fun register() {
        inputManager?.registerInputDeviceListener(inputDeviceListener, null)
        registered = this
        refreshControllers()
        listeners.forEach { (_, listener) -> listener.register() }
    }

    fun unregister() {
        inputManager?.unregisterInputDeviceListener(inputDeviceListener)
        if (registered === this) registered = null
        listeners.forEach { (_, listener) -> listener.unregister() }
    }

    private fun refreshControllers() {
        val motionEnabledInputDevices = NativeInput.getMotionEnabledControllerDescriptors().toSet()
        val currentDevices = listGameControllers()
            .filter { motionEnabledInputDevices.contains(GccVirtualPads.stableDescriptor(it)) }
            .associateBy { GccVirtualPads.stableDescriptor(it) }

        // A controller announced again has a new id: its old sensors say nothing any more.
        val toRemove = listeners.filter { (descriptor, listener) ->
            currentDevices[descriptor]?.id != listener.deviceId
        }.keys
        for (descriptor in toRemove) {
            listeners[descriptor]?.unregister()
            listeners.remove(descriptor)
        }

        val toAdd = currentDevices.keys - listeners.keys
        for (descriptor in toAdd) {
            val inputDevice = currentDevices[descriptor] ?: continue
            val listener = ControllerSensorEventListener(descriptor, inputDevice)
            listener.register()
            listeners[descriptor] = listener
        }
    }

    private val inputDeviceListener = object : InputDeviceListener {
        override fun onInputDeviceChanged() = refreshControllers()
    }
}