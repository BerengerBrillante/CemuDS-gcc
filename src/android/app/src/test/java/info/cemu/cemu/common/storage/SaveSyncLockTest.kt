// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class SaveSyncLockTest {
    private val file = File.createTempFile("save", ".lock").apply { deleteOnExit() }

    @Test
    fun oneCopyAtATime() = runBlocking {
        val lock = SaveSyncLock()
        val inside = AtomicInteger()
        var most = 0
        val jobs = List(5) {
            launch(Dispatchers.IO) {
                lock.withLock(file) {
                    val now = inside.incrementAndGet()
                    synchronized(lock) { most = maxOf(most, now) }
                    delay(20)
                    inside.decrementAndGet()
                }
            }
        }
        jobs.forEach { it.join() }
        assertEquals(1, most)
    }

    @Test
    fun aCopyInsideACopyDoesNotWaitForItself() = runBlocking {
        val lock = SaveSyncLock()
        val result = withTimeout(5_000) { lock.withLock(file) { lock.withLock(file) { 7 } } }
        assertEquals(7, result)
    }

    @Test
    fun aFailedCopyFreesTheLock() = runBlocking {
        val lock = SaveSyncLock()
        runCatching { lock.withLock<Unit>(file) { error("no") } }
        assertEquals(1, withTimeout(5_000) { lock.withLock(file) { 1 } })
    }
}
