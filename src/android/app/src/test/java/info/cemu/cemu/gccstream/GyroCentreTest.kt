// SPDX-License-Identifier: MPL-2.0
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.

package info.cemu.cemu.gccstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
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
    fun centreFlattensALeaningSensorAndLeavesTheOtherSourceAlone() {
        // The AYN Thor lying still on a table.
        val lying = floatArrayOf(0f, 0f, 0f, 0.158f, -0.188f, 0.995f)
        GyroCentre.apply(GyroCentre.Source.CONSOLE, lying.copyOf(), { false })
        assertTrue(GyroCentre.setFromCurrent(GyroCentre.Source.CONSOLE, wheel = false))
        val centred = lying.copyOf().also { GyroCentre.apply(GyroCentre.Source.CONSOLE, it, { false }) }
        assertEquals(0f, centred[3], 1e-4f)
        assertEquals(0f, centred[4], 1e-4f)
        val streamed = lying.copyOf().also { GyroCentre.apply(GyroCentre.Source.STREAM, it, { false }) }
        assertEquals(0.158f, streamed[3], 0f)
    }

    @Test
    fun noWheelCentreWhenFlat() {
        assertNull(GyroCentre.wheelRotation(floatArrayOf(0.05f, 0.1f, 0.99f)))
    }

    private fun gravity(sensitivity: Int, wheel: Boolean, x: Float, y: Float, z: Float): FloatArray {
        GyroCentre.setSensitivity(GyroCentre.Source.STREAM, sensitivity)
        val v = floatArrayOf(0.1f, 0.2f, 0.3f, x, y, z)
        GyroCentre.apply(GyroCentre.Source.STREAM, v) { wheel }
        GyroCentre.setSensitivity(GyroCentre.Source.STREAM, 100)
        return v
    }

    private fun degrees(radians: Float) = Math.toDegrees(radians.toDouble()).toFloat()

    @Test
    fun usualSensitivityChangesNothing() {
        assertEquals(listOf(0.1f, 0.2f, 0.3f, 0.5f, 0.6f, 0.62f), gravity(100, false, 0.5f, 0.6f, 0.62f).toList())
    }

    @Test
    fun sensitivityAmplifiesTheSidewaysTiltButNotTheLeanBack() {
        val roll = Math.toRadians(20.0); val lean = Math.toRadians(45.0)
        val v = gravity(
            200, false, sin(roll).toFloat(), (cos(roll) * sin(lean)).toFloat(), (cos(roll) * cos(lean)).toFloat(),
        )
        assertEquals(0.2f, v[0], 1e-6f)
        assertEquals(40f, degrees(kotlin.math.asin(v[3])), 0.01f)
        assertEquals(45f, degrees(kotlin.math.atan2(v[4], v[5])), 0.01f)
        assertEquals(1f, sqrt(v[3] * v[3] + v[4] * v[4] + v[5] * v[5]), 1e-4f)
    }

    @Test
    fun sensitivityFollowsAWheelPastHalfATurn() {
        GyroCentre.setSensitivity(GyroCentre.Source.STREAM, 150)
        for (degree in 0..200 step 5) {
            val a = Math.toRadians(degree.toDouble())
            val v = floatArrayOf(0f, 0f, 1f, sin(a).toFloat() * 0.8f, cos(a).toFloat() * 0.8f, 0.6f)
            GyroCentre.apply(GyroCentre.Source.STREAM, v) { true }
            assertEquals(1.5f, v[2], 1e-6f)
            assertEquals(sin(a * 1.5).toFloat() * 0.8f, v[3], 1e-3f)
            assertEquals(cos(a * 1.5).toFloat() * 0.8f, v[4], 1e-3f)
            assertEquals(0.6f, v[5], 0f)
        }
        GyroCentre.setSensitivity(GyroCentre.Source.STREAM, 100)
    }
}
