// SPDX-License-Identifier: MPL-2.0
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.

package info.cemu.cemu.gccstream

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * CemuDS-gcc: the "centre" of the GamePad's motion, kept per game. The console and the device the
 * GamePad is streamed to each have their own: they are not held alike, and their sensors differ.
 *
 * The rest position is a GamePad lying flat, as on a Wii U. The player can choose another one
 * (the device tilted, as it is comfortably held): the device's motion is then turned so that
 * this position reads as flat. Kept for the game, on the console that runs it.
 */
object GyroCentre {
    // Up to 0.2.6 the centres made up for wrong axes ("gcc_gyro_centre"): they are not taken over.
    private const val PREFS = "gcc_gyro_centre_flat"

    private lateinit var prefs: SharedPreferences

    enum class Source(internal val prefix: String) {
        // "console_" centres could be taken with swapped axes (see DeviceMotionHandler): not taken over.
        CONSOLE("screen_"), STREAM("");

        /**
         * Rotation applied to the gyroscope and accelerometer (3x3, rows), then the sideways gravity
         * (g) removed beforehand. Null without a centre.
         */
        @Volatile
        internal var rotation: FloatArray? = null

        /** Accelerometer (g) before the rotation, smoothed: the tap on the menu shakes the console. */
        internal val accel = FloatArray(3)

        /** How far the game is told the GamePad moved, for the same gesture (percent). */
        @Volatile
        internal var sensitivity = DEFAULT_SENSITIVITY

        internal val wheel = Wheel()
    }

    /** The wheel's angle, followed past half a turn. */
    class Wheel {
        internal var angle = 0f
    }

    const val DEFAULT_SENSITIVITY = 100
    const val MIN_SENSITIVITY = 50
    const val MAX_SENSITIVITY = 200
    const val SENSITIVITY_STEP = 10
    const val SENSITIVITY_SLIDER_STEPS = (MAX_SENSITIVITY - MIN_SENSITIVITY) / SENSITIVITY_STEP - 1
    private const val PREF_SENSITIVITY = "console_sensitivity"

    /** That of the console is kept; the device the GamePad is streamed to keeps and sends its own. */
    fun setSensitivity(source: Source, percent: Int) {
        val value = percent.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY)
        source.sensitivity = value
        source.wheel.angle = 0f
        if (source == Source.CONSOLE) prefs.edit().putInt(PREF_SENSITIVITY, value).apply()
    }

    fun sensitivity(source: Source) = source.sensitivity

    @Volatile
    private var gameKey: String? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        Source.CONSOLE.sensitivity = prefs.getInt(PREF_SENSITIVITY, DEFAULT_SENSITIVITY)
            .coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY)
    }

    /** The game being played (its launch path): its saved centre is used. */
    fun setGame(key: String?) {
        gameKey = key
        for (source in Source.entries) {
            source.rotation = key?.let { k -> prefs.getString(prefKey(source, k), null)?.let(::parse) }
            source.wheel.angle = 0f
        }
    }

    /**
     * The device's position now becomes the centre, for this game. With [wheel], the game reads the
     * GamePad as a steering wheel: only the angle of the wheel is centred, its axis must not move.
     * False when this position cannot be a centre (a wheel lying flat, or no motion received).
     */
    fun setFromCurrent(source: Source, wheel: Boolean): Boolean {
        val a = source.accel.copyOf()
        val n = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
        if (n < 0.3f) return false
        for (i in 0..2) a[i] /= n
        // The gravity of a GamePad lying flat, in the device's axes.
        val r = if (wheel) wheelRotation(a) ?: return false else flatCentre(a, n)
        source.rotation = r
        gameKey?.let { prefs.edit().putString(prefKey(source, it), r.joinToString(",")).apply() }
        return true
    }

    /** Back to the GamePad's own centre, for this game. */
    fun clear(source: Source) {
        source.rotation = null
        gameKey?.let { prefs.edit().remove(prefKey(source, it)).apply() }
    }

    fun isSet(source: Source) = source.rotation != null

    /**
     * Gyroscope x, y, z then accelerometer x, y, z: turned in place by the centre, then amplified by
     * the sensitivity. [isWheel] tells whether the game reads the GamePad as a steering wheel.
     */
    fun apply(source: Source, v: FloatArray, isWheel: () -> Boolean) {
        val a = source.accel
        val isFirst = a.all { it == 0f }
        for (i in 0..2) a[i] = if (isFirst) v[3 + i] else a[i] + (v[3 + i] - a[i]) * 0.1f
        val r = source.rotation
        if (r != null) {
            v[3] -= r[9]
            turn(r, v, 0)
            turn(r, v, 3)
        }
        amplify(source.sensitivity, source.wheel, v, hasCentre = r != null, isWheel)
    }

    private fun amplify(percent: Int, wheel: Wheel, v: FloatArray, hasCentre: Boolean, isWheel: () -> Boolean) {
        if (percent == DEFAULT_SENSITIVITY) return
        val s = percent / 100f
        if (isWheel()) amplifyWheel(wheel, v, s) else amplifyTilt(v, s, hasCentre)
    }

    /**
     * The sensitivity of a controller, which has no centre. [v] is like that of [apply], but in a
     * controller's axes: y out of its face and z towards the player.
     */
    fun applyToController(percent: Int, wheel: Wheel, v: FloatArray, isWheel: () -> Boolean) {
        if (percent == DEFAULT_SENSITIVITY) return
        for (o in 0..3 step 3) {
            val y = v[o + 1]
            v[o + 1] = -v[o + 2]
            v[o + 2] = y
        }
        amplify(percent, wheel, v, hasCentre = false, isWheel)
        for (o in 0..3 step 3) {
            val y = v[o + 1]
            v[o + 1] = v[o + 2]
            v[o + 2] = -y
        }
    }

    /** Only the angle around the screen's normal. */
    private fun amplifyWheel(wheel: Wheel, v: FloatArray, s: Float) {
        v[2] *= s
        val n = hypot(v[3], v[4])
        // Lying flat, gravity does not tell the wheel's angle.
        if (n < 0.1f) return
        val turn = 2 * PI.toFloat()
        val angle = atan2(v[3], v[4])
        wheel.angle = angle + turn * ((wheel.angle - angle) / turn).roundToInt()
        v[3] = n * sin(wheel.angle * s)
        v[4] = n * cos(wheel.angle * s)
    }

    /**
     * The tilt away from the centre. Without a chosen centre the console leans back in the player's
     * hands all the time: amplifying that too would tip it over, so gravity is only amplified sideways.
     */
    private fun amplifyTilt(v: FloatArray, s: Float, hasCentre: Boolean) {
        for (i in 0..2) v[i] *= s
        val x = v[3]; val y = v[4]; val z = v[5]
        val n = sqrt(x * x + y * y + z * z)
        val half = PI.toFloat() / 2
        if (hasCentre) {
            val h = hypot(x, y)
            if (h < 1e-4f) return
            val angle = atan2(h, z)
            // Not past the vertical, unless the console itself is.
            val wanted = if (s > 1) max(angle, min(angle * s, half)) else angle * s
            val k = n * sin(wanted) / h
            v[3] = x * k; v[4] = y * k; v[5] = n * cos(wanted)
        } else {
            val h = hypot(y, z)
            if (h < 1e-4f) return
            val wanted = (atan2(x, h) * s).coerceIn(-half, half)
            val k = n * cos(wanted) / h
            v[3] = n * sin(wanted); v[4] = y * k; v[5] = z * k
        }
    }

    private fun turn(r: FloatArray, v: FloatArray, o: Int) {
        val x = v[o]; val y = v[o + 1]; val z = v[o + 2]
        v[o] = r[0] * x + r[1] * y + r[2] * z
        v[o + 1] = r[3] * x + r[4] * y + r[5] * z
        v[o + 2] = r[6] * x + r[7] * y + r[8] * z
    }

    /** The turn around the screen's normal that puts the wheel straight, or null when it lies flat. */
    internal fun wheelRotation(up: FloatArray): FloatArray? {
        val n = sqrt(up[0] * up[0] + up[1] * up[1])
        if (n < 0.35f) return null
        val s = up[0] / n
        val c = up[1] / n
        return floatArrayOf(c, -s, 0f, s, c, 0f, 0f, 0f, 1f, 0f)
    }

    /**
     * Makes the unit gravity [up], measured with this [magnitude] (g), read as flat. The sideways part is most often a badly calibrated
     * sensor: it is subtracted. Turning the axes to hide it would make leaning the device back and
     * forth steer sideways too.
     */
    internal fun flatCentre(up: FloatArray, magnitude: Float = 1f): FloatArray {
        val x = up[0]
        // Really held on its side.
        if (abs(x) > 0.5f) return rotationBetween(up, floatArrayOf(0f, 0f, 1f)) + 0f
        val n = hypot(up[1], up[2])
        val s = up[1] / n
        val c = up[2] / n
        return floatArrayOf(1f, 0f, 0f, 0f, c, -s, 0f, s, c, x * magnitude)
    }

    /** The smallest rotation taking the unit vector [from] to the unit vector [to]. */
    private fun rotationBetween(from: FloatArray, to: FloatArray): FloatArray {
        val kx = from[1] * to[2] - from[2] * to[1]
        val ky = from[2] * to[0] - from[0] * to[2]
        val kz = from[0] * to[1] - from[1] * to[0]
        val s = sqrt(kx * kx + ky * ky + kz * kz)
        val c = from[0] * to[0] + from[1] * to[1] + from[2] * to[2]
        if (s < 1e-5f) {
            // Already flat, or face down: turn half a turn around x.
            return if (c > 0) floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
            else floatArrayOf(1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f)
        }
        val x = kx / s; val y = ky / s; val z = kz / s
        val t = 1 - c
        return floatArrayOf(
            c + x * x * t, x * y * t - z * s, x * z * t + y * s,
            y * x * t + z * s, c + y * y * t, y * z * t - x * s,
            z * x * t - y * s, z * y * t + x * s, c + z * z * t,
        )
    }

    internal fun parse(text: String): FloatArray? {
        val r = text.split(",").mapNotNull { it.toFloatOrNull() }.toFloatArray()
        return when {
            r.size == 10 -> r
            r.size != 9 -> null
            // Older centres were only a rotation. That of a wheel stays one.
            abs(r[6]) < 1e-6f && abs(r[7]) < 1e-6f && r[8] > 0 -> r + 0f
            // The last row is the gravity it made flat.
            else -> flatCentre(floatArrayOf(r[6], r[7], r[8]))
        }
    }

    private fun prefKey(source: Source, game: String) = source.prefix + "centre_" + game.hashCode()
}
