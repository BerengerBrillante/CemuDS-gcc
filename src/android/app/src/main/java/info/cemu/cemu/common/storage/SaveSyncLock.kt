// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * One save copy at a time, over the app's two processes (the lists and the game): a game started
 * while the saves of the last one are still being copied waits for them. A copy that calls
 * another one keeps the lock. If its process dies, Android frees it.
 */
class SaveSyncLock {
    private class Held : AbstractCoroutineContextElement(Held) {
        companion object Key : CoroutineContext.Key<Held>
    }

    private val mutex = Mutex()

    suspend fun <T> withLock(file: File, block: suspend () -> T): T {
        if (currentCoroutineContext()[Held] != null) return withContext(Dispatchers.IO) { block() }
        return mutex.withLock {
            withContext(Dispatchers.IO + Held()) {
                RandomAccessFile(file, "rw").use { opened ->
                    opened.channel.lock().use { block() }
                }
            }
        }
    }
}
