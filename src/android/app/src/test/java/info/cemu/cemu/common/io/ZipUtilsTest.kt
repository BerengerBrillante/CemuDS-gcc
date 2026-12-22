// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipUtilsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun zip(name: String) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { it.putNextEntry(ZipEntry(name)); it.write("x".toByteArray()); it.closeEntry() }
    }.toByteArray().inputStream()

    @Test
    fun extractsInSubfolders() {
        val target = File(folder.root, "target")
        unzip(zip("a/b/file.txt"), target.path)
        assertEquals("x", File(target, "a/b/file.txt").readText())
    }

    @Test
    fun refusesToWriteOutsideTheFolder() {
        val target = folder.newFolder("target")
        assertThrows(IOException::class.java) { unzip(zip("../evil.txt"), target.path) }
        assertThrows(IOException::class.java) { unzip(zip("a/../../target2/evil.txt"), target.path) }
        assertFalse(File(folder.root, "evil.txt").exists())
    }
}
