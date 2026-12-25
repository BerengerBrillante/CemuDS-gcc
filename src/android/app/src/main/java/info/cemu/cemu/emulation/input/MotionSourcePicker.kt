// SPDX-License-Identifier: MPL-2.0
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.

package info.cemu.cemu.emulation.input

import kotlin.math.abs
import kotlin.math.max

/**
 * CemuDS-gcc: Gaming Control Center can send the console's own motion through "Virtual-P1", with the
 * axes of the panel instead of those of the turned screen, and without our centre or sensitivity. The
 * console's sensor is then better. But the same pad can also carry the motion of a real controller,
 * which must win over the console's.
 *
 * What tells them apart is how fast they turn: a copy of the console's motion turns with the console.
 */
internal class MotionSourcePicker(private val onChanged: (isConsole: Boolean) -> Unit) {
    // The copy comes a little later than the original: compared with the last moments.
    private val console = FloatArray(HISTORY)
    private var consoleCount = 0
    private var score = 0
    private var isConsole = true

    /** A pad is compared with the console, and its motion is the console's. */
    @Volatile
    var isRepeatingConsole = false
        private set

    /** A Gaming Control Center pad with motion is there: until it moves by itself, the console is used. */
    @Synchronized
    fun start() {
        consoleCount = 0
        score = 0
        isConsole = true
        isRepeatingConsole = true
        onChanged(true)
    }

    @Synchronized
    fun stop() {
        isRepeatingConsole = false
        onChanged(false)
    }

    /** Rotation speed of the console (rad/s). */
    @Synchronized
    fun onConsole(speed: Float) {
        console[consoleCount++ % HISTORY] = speed
    }

    /** Rotation speed of the pad (rad/s). */
    @Synchronized
    fun onPad(speed: Float) {
        if (consoleCount < HISTORY) return
        val high = console.max()
        // Nothing moves: nothing to learn.
        if (max(speed, high) < MOVING) return
        val nearest = speed.coerceIn(console.min(), high)
        val isCopy = abs(speed - nearest) < TOLERANCE + nearest * 0.15f
        score = (score + if (isCopy) 1 else -1).coerceIn(-DECISION, DECISION)
        val now = if (score == DECISION) true else if (score == -DECISION) false else isConsole
        if (now != isConsole) {
            isConsole = now
            isRepeatingConsole = now
            onChanged(now)
        }
    }

    /** The pad tilts without any gyro (a real Wii Remote): no speed to compare, but not the console's motion. */
    @Synchronized
    fun onTiltWithoutGyro() {
        if (!isConsole) return
        score = -DECISION
        isConsole = false
        isRepeatingConsole = false
        onChanged(false)
    }

    private companion object {
        const val HISTORY = 8
        const val DECISION = 15
        const val MOVING = 0.6f
        const val TOLERANCE = 0.2f
    }
}
