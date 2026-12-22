// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Surface

/**
 * On the device that plays: its gyroscope and accelerometer go to the console (the GamePad's
 * motion), and the game's vibration comes back to its motor. Same axes as Cemu's own
 * DeviceMotionHandler: turned like the screen, acceleration in g.
 */
class ReceiverSensors(context: Context, private val rotation: () -> Int) : SensorEventListener {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val gyroscope = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val vibrator: Vibrator? =
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator

    @Volatile
    private var target: GamePadReceiver? = null
    private val gyro = FloatArray(3)
    private val accel = FloatArray(3)
    private var hasGyro = false
    private var hasAccel = false

    fun start(receiver: GamePadReceiver) {
        target = receiver
        val m = sensorManager ?: return
        if (gyroscope == null || accelerometer == null) return
        m.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME)
        m.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        target = null
        sensorManager?.unregisterListener(this)
        vibrator?.cancel()
    }

    /** CemuDS-gcc: strength of the vibration, 0 to 1 (set in the menu). */
    @Volatile var strength = 1f

    fun vibrate(milliseconds: Int, amplitude: Int) {
        val v = vibrator ?: return
        val scaled = (amplitude * strength).toInt()
        if (milliseconds <= 0 || amplitude <= 0 || scaled <= 0) {
            v.cancel()
            return
        }
        v.vibrate(VibrationEffect.createOneShot(milliseconds.toLong(), scaled.coerceIn(1, 255)))
    }

    override fun onSensorChanged(event: SensorEvent) {
        val r = target ?: return
        val values = event.values
        val out = if (event.sensor.type == Sensor.TYPE_GYROSCOPE) gyro else accel
        val x: Float
        val y: Float
        when (rotation()) {
            Surface.ROTATION_0 -> { x = values[0]; y = values[1] }
            Surface.ROTATION_90 -> { x = -values[1]; y = values[0] }
            Surface.ROTATION_180 -> { x = -values[0]; y = -values[1] }
            else -> { x = values[1]; y = -values[0] }
        }
        out[0] = x; out[1] = y; out[2] = values[2]
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) hasGyro = true else hasAccel = true
        if (hasGyro && hasAccel) {
            hasGyro = false
            hasAccel = false
            val g = SensorManager.GRAVITY_EARTH
            r.sendMotion(floatArrayOf(gyro[0], gyro[1], gyro[2], accel[0] / g, accel[1] / g, accel[2] / g))
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
}
