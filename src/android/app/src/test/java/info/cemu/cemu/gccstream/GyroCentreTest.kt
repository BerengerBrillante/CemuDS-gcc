// SPDX-License-Identifier: MPL-2.0
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.

package info.cemu.cemu.gccstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.sqrt

class GyroCentreTest {
    @Test
    fun wheelCentreStraightensTheWheelAndKeepsItsAxis() {
        // Turned by 30 degrees, screen leaning back.
        val up = floatArrayOf(0.4f, 0.4f * sqrt(3f), 0.6f)
        val r = GyroCentre.wheelRotation(up)!!
        val out = FloatArray(3) { r[it * 3] * up[0] + r[it * 3 + 1] * up[1] + r[it * 3 + 2] * up[2] }
        assertEquals(0f, out[0], 1e-5f)
        assertEquals(0.8f, out[1], 1e-5f)
        assertEquals(0.6f, out[2], 1e-5f)
        // The gyroscope around the screen's normal goes through unchanged.
        assertEquals(listOf(0f, 0f, 1f), listOf(r[2], r[5], r[8]))
    }

    @Test
    fun noWheelCentreWhenFlat() {
        assertNull(GyroCentre.wheelRotation(floatArrayOf(0.05f, 0.1f, 0.99f)))
    }
}
