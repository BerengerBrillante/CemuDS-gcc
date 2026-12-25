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

    /** A sensor that reads 0.13 g sideways: leaning the console back and forth must not steer. */
    private fun assertLeaningDoesNotSteer(centre: FloatArray, sensitivity: Int, tolerance: Float = 1e-5f) {
        val source = GyroCentre.Source.STREAM
        source.rotation = centre
        source.sensitivity = sensitivity
        for (degree in -10..80 step 5) {
            val a = Math.toRadians(degree.toDouble())
            val v = floatArrayOf(1f, 0f, 0f, 0.13f, sin(a).toFloat(), cos(a).toFloat())
            GyroCentre.apply(source, v) { false }
            assertEquals(0f, v[1], 1e-6f)
            assertEquals(0f, v[2], 1e-6f)
            assertEquals(0f, v[3], tolerance)
            if (sensitivity == 100) assertEquals(degree - 35f, degrees(kotlin.math.atan2(v[4], v[5])), 0.1f)
        }
        source.rotation = null
        source.sensitivity = 100
    }

    @Test
    fun leaningBackAndForthDoesNotSteer() {
        val a = Math.toRadians(35.0)
        val n = sqrt(1 + 0.13f * 0.13f)
        val centre = GyroCentre.flatCentre(floatArrayOf(0.13f / n, sin(a).toFloat() / n, cos(a).toFloat() / n), n)
        for (sensitivity in listOf(50, 100, 150, 200)) assertLeaningDoesNotSteer(centre, sensitivity)
    }

    @Test
    fun anOlderCentreIsTakenOver() {
        val a = Math.toRadians(35.0)
        val n = sqrt(1 + 0.13f * 0.13f)
        val x = 0.13f / n; val y = sin(a).toFloat() / n; val z = cos(a).toFloat() / n
        // The smallest rotation taking (x, y, z) to (0, 0, 1), as it was saved.
        val k = 1 / (1 + z)
        val old = listOf(1 - x * x * k, -x * y * k, -x, -x * y * k, 1 - y * y * k, -y, x, y, z)
        // How strong the gravity read then was not saved: 0.1 degree is left.
        assertLeaningDoesNotSteer(GyroCentre.parse(old.joinToString(","))!!, 150, tolerance = 2e-3f)
        val wheel = GyroCentre.parse("0.8,-0.6,0.0,0.6,0.8,0.0,0.0,0.0,1.0")!!
        assertEquals(listOf(0.8f, -0.6f, 0f, 0.6f, 0.8f, 0f, 0f, 0f, 1f, 0f), wheel.toList())
    }

    @Test
    fun `a controller's tilt is amplified in its own axes`() {
        // Lying flat, gravity is along y; leaning 20 degrees sideways moves it to x.
        val lean = Math.toRadians(20.0)
        val v = floatArrayOf(0.1f, 0.2f, 0.3f, Math.sin(lean).toFloat(), Math.cos(lean).toFloat(), 0f)
        GyroCentre.applyToController(100, GyroCentre.Wheel(), v) { false }
        assertEquals(Math.sin(lean).toFloat(), v[3], 1e-4f)
        GyroCentre.applyToController(200, GyroCentre.Wheel(), v) { false }
        val twice = Math.toRadians(40.0)
        val expected = floatArrayOf(0.2f, 0.4f, 0.6f, Math.sin(twice).toFloat(), Math.cos(twice).toFloat(), 0f)
        for (i in expected.indices) assertEquals("value $i", expected[i], v[i], 1e-4f)
    }
}
