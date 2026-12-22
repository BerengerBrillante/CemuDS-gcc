// SPDX-License-Identifier: MPL-2.0
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.

package info.cemu.cemu.gccstream

import android.content.Context
import android.content.SharedPreferences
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
        CONSOLE("console_"), STREAM("");

        /** Rotation applied to the gyroscope and accelerometer (3x3, rows), or null. */
        @Volatile
        internal var rotation: FloatArray? = null

        /** Accelerometer (g) before the rotation, smoothed: the tap on the menu shakes the console. */
        internal val accel = FloatArray(3)
    }

    @Volatile
    private var gameKey: String? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** The game being played (its launch path): its saved centre is used. */
    fun setGame(key: String?) {
        gameKey = key
        for (source in Source.entries) {
            source.rotation = key?.let { k -> prefs.getString(prefKey(source, k), null)?.let(::parse) }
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
        val r = if (wheel) wheelRotation(a) ?: return false else rotationBetween(a, floatArrayOf(0f, 0f, 1f))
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

    /** Gyroscope x, y, z then accelerometer x, y, z: turned in place by the centre. */
    fun apply(source: Source, v: FloatArray) {
        val a = source.accel
        val isFirst = a.all { it == 0f }
        for (i in 0..2) a[i] = if (isFirst) v[3 + i] else a[i] + (v[3 + i] - a[i]) * 0.1f
        val r = source.rotation ?: return
        turn(r, v, 0)
        turn(r, v, 3)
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
        return floatArrayOf(c, -s, 0f, s, c, 0f, 0f, 0f, 1f)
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

    private fun parse(text: String): FloatArray? =
        text.split(",").mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 9 }?.toFloatArray()

    private fun prefKey(source: Source, game: String) = source.prefix + "centre_" + game.hashCode()
}
