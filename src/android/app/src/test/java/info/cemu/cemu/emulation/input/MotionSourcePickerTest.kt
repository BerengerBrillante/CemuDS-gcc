// SPDX-License-Identifier: MPL-2.0
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.

package info.cemu.cemu.emulation.input

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class MotionSourcePickerTest {
    private val changes = mutableListOf<Boolean>()
    private val picker = MotionSourcePicker { changes += it }

    /** 50 samples a second. */
    private fun play(seconds: Int, console: (Double) -> Double, pad: (Double) -> Double) {
        for (i in 0 until seconds * 50) {
            picker.onConsole(abs(console(i / 50.0)).toFloat())
            picker.onPad(abs(pad(i / 50.0)).toFloat())
        }
    }

    private fun gesture(t: Double) = 3 * sin(t * 9)

    @Test
    fun aLateCopyOfTheConsoleStaysTheConsole() {
        picker.start()
        play(20, ::gesture) { gesture(it - 0.06) }
        assertEquals(listOf(true), changes)
    }

    @Test
    fun aRealControllerWinsThenTheConsoleComesBack() {
        picker.start()
        play(5, { 0.02 }, { 0.02 })
        assertEquals(listOf(true), changes)
        play(2, { 0.02 }, ::gesture)
        assertEquals(listOf(true, false), changes)
        play(5, { 0.02 }, { 0.02 })
        assertEquals(listOf(true, false), changes)
        play(3, ::gesture, ::gesture)
        assertEquals(listOf(true, false, true), changes)
        picker.stop()
        assertEquals(false, changes.last())
    }

    @Test
    fun aRemoteWithoutGyroWinsUntilTheConsoleIsRepeatedAgain() {
        picker.start()
        play(2, { 0.02 }) { 0.0 }
        picker.onTiltWithoutGyro()
        picker.onTiltWithoutGyro()
        assertEquals(listOf(true, false), changes)
        play(3, ::gesture) { 0.0 }
        assertEquals(listOf(true, false), changes)
        play(3, ::gesture, ::gesture)
        assertEquals(listOf(true, false, true), changes)
    }

    @Test
    fun aRealControllerLyingStillLeavesTheChoiceToWhatMoves() {
        picker.start()
        // The console is carried around while the player's own controller rests: the console moves alone.
        play(2, ::gesture) { 0.0 }
        assertEquals(false, changes.last())
    }
}
