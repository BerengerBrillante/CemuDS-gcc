// SPDX-License-Identifier: MPL-2.0
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.

package info.cemu.cemu.emulation.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldButtonsTest {
    private val released = mutableListOf<Pair<String, Int>>()
    private val buttons = HeldButtons { controller, key -> released += controller to key }

    private fun down(pad: String = "p1", key: Int = 96) = buttons.keeps(pad, key, true, false, true)
    private fun up(pad: String = "p1", key: Int = 96) = buttons.keeps(pad, key, false, false, true)
    private fun cancel(pad: String = "p1", key: Int = 96, focus: Boolean = true) =
        buttons.keeps(pad, key, false, true, focus)

    @Test
    fun aCancelledButtonStaysHeldUntilItsRealRelease() {
        assertFalse(down())
        assertTrue(cancel())
        assertFalse(up())
        buttons.releaseAll()
        assertTrue(released.isEmpty())
    }

    @Test
    fun losingTheWindowReleases() {
        down()
        assertFalse(cancel(focus = false))
        down()
        cancel()
        buttons.releaseAll()
        buttons.releaseAll()
        assertEquals(listOf("p1" to 96), released)
    }

    @Test
    fun aControllerThatLeavesReleasesOnlyItsButtons() {
        down("p1"); down("p2")
        cancel("p1"); cancel("p2")
        buttons.keepOnly(listOf("p2"))
        assertEquals(listOf("p1" to 96), released)
    }
}
