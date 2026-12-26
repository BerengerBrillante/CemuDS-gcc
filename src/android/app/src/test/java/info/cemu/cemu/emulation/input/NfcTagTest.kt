// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import info.cemu.cemu.emulation.isAmiibo
import info.cemu.cemu.settings.amiibo.renamed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NfcTagTest {
    private fun tag(size: Int) = ByteArray(size).also {
        if (size > 11) {
            it[10] = 0x0F
            it[11] = 0xE0.toByte()
        }
    }

    @Test
    fun `an amiibo is known by its size and its lock bytes`() {
        assertTrue(isAmiibo(tag(540)))
        assertTrue(isAmiibo(tag(572)))
        assertFalse(isAmiibo(tag(512)))
        assertFalse(isAmiibo(ByteArray(0)))
        assertFalse(isAmiibo(ByteArray(540)))
    }

    @Test
    fun `a renamed figure stays in its folder and keeps its extension`() {
        val old = File("nfc", "amiibo-04A1.bin")
        assertEquals(File("nfc", "Mario.bin"), renamed(old, " Mario "))
        assertNull(renamed(old, ""))
        assertNull(renamed(old, "../settings"))
        assertNull(renamed(old, ".."))
        assertNull(renamed(old, "a/b"))
    }
}
