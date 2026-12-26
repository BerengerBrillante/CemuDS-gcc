// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.games.list

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CarouselShapeTest {
    @Test
    fun `the middle is the biggest, then its neighbours`() {
        assertEquals(1f, CarouselShape.size(0f), 0f)
        assertTrue(CarouselShape.size(1f) < 1f && CarouselShape.size(1f) > CarouselShape.size(2f))
        assertEquals(CarouselShape.size(1f), CarouselShape.size(-1f), 0f)
        assertEquals(CarouselShape.SMALL, CarouselShape.size(7.3f), 0f)
    }

    @Test
    fun `sizes and places change little by little`() {
        var d = -4f
        while (d < 4f) {
            assertTrue(abs(CarouselShape.size(d + 0.01f) - CarouselShape.size(d)) < 0.01f)
            assertTrue(abs(CarouselShape.push(d + 0.01f) - CarouselShape.push(d)) < 0.01f)
            d += 0.01f
        }
    }

    @Test
    fun `games never overlap and keep their gaps`() {
        for (step in 0..100) for (k in -5..4) {
            val a = k + step / 100f
            val b = a + 1
            val centres = CarouselShape.SMALL + CarouselShape.push(b) - CarouselShape.push(a)
            val gap = centres - (CarouselShape.size(a) + CarouselShape.size(b)) / 2
            assertTrue("$a: $gap", gap > -0.04f)
            if (step == 0) assertEquals(0f, gap, 0.0001f)
        }
    }
}
