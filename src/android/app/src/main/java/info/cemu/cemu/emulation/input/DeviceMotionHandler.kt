package info.cemu.cemu.emulation.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import info.cemu.cemu.gccstream.GyroCentre
import info.cemu.cemu.nativeinterface.NativeInput
import kotlin.math.sqrt


/**
 * [rotation] is that of the screen, read for each sample: at the start of a game the screen may not have
 * turned yet, and the player can turn the console upside down. A wrong one swaps the axes.
 */
class DeviceMotionHandler(context: Context, private val rotation: () -> Int) : SensorEventListener {
    private data class SensorValues(val x: Float, val y: Float, val z: Float)

    private val sensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer =
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope =
        sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val hasMotionData = accelerometer != null && gyroscope != null
    private var gyroValues = SensorValues(0f, 0f, 0f)
    private var hasGyroData = false
    private var accelValues = SensorValues(0f, 0f, 0f)
    private var hasAccelData = false
    private var isListening = false
    private var isActive = false

    fun setIsListening(isListening: Boolean) {
        this.isListening = isListening
        if (isListening && !isActive) {
            startListening()
        } else if (!isListening && isActive) {
            stopListening()
        }
    }

    fun pauseListening() {
        if (isActive) {
            stopListening()
        }
    }

    fun resumeListening() {
        if (isListening && !isActive) {
            startListening()
        }
    }

    private fun startListening() {
        if (!hasMotionData || isActive) {
            return
        }

        isActive = true

        info.cemu.cemu.gccstream.StreamPads.isLocalMotionActive = true
        NativeInput.setDeviceMotionEnabled(true)
        sensorManager.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME)
        sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopListening() {
        if (!hasMotionData || !isActive) {
            return
        }

        isActive = false

        info.cemu.cemu.gccstream.StreamPads.isLocalMotionActive = false
        // The GamePad streamed to another device keeps its motion on.
        if (!info.cemu.cemu.gccstream.StreamPads.isDeviceRemote) NativeInput.setDeviceMotionEnabled(false)
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val values = event.values

        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            gyroValues = getSensorEventValues(values)
            hasGyroData = true
        } else if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            accelValues = getSensorEventValues(values)
            hasAccelData = true
        }

        // GamePad streamed to another device: its sensors move the GamePad, not this console's.
        if (info.cemu.cemu.gccstream.StreamPads.isDeviceRemote) return
        if (hasAccelData && hasGyroData) {
            hasAccelData = false
            hasGyroData = false
            val m = floatArrayOf(
                gyroValues.x,
                gyroValues.y,
                gyroValues.z,
                accelValues.x / SensorManager.GRAVITY_EARTH,
                accelValues.y / SensorManager.GRAVITY_EARTH,
                accelValues.z / SensorManager.GRAVITY_EARTH,
            )
            ControllerMotionHandler.gccSource.onConsole(sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]))
            // CemuDS-gcc: the centre chosen for this game.
            GyroCentre.apply(GyroCentre.Source.CONSOLE, m, NativeInput::usesWheelMotion)
            NativeInput.onDeviceMotion(event.timestamp, m[0], m[1], m[2], m[3], m[4], m[5])
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}

    private fun getSensorEventValues(values: FloatArray): SensorValues {
        val x: Float
        val y: Float
        val z = values[2]

        when (rotation()) {
            Surface.ROTATION_0 -> {
                x = values[0]
                y = values[1]
            }

            Surface.ROTATION_90 -> {
                x = -values[1]
                y = values[0]
            }

            Surface.ROTATION_180 -> {
                x = -values[0]
                y = -values[1]
            }

            else /*Surface.ROTATION_270*/ -> {
                x = values[1]
                y = -values[0]
            }
        }
        return SensorValues(x, y, z)
    }
}