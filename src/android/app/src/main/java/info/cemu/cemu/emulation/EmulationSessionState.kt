package info.cemu.cemu.emulation

import android.content.Context
import info.cemu.cemu.common.storage.CemuDataStorage
import info.cemu.cemu.common.storage.CemuSaveSyncManager
import info.cemu.cemu.common.storage.SaveSyncJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

object EmulationSessionState {
    private val activeSessions = AtomicInteger(0)

    val isEmulationRunning: Boolean
        get() = activeSessions.get() > 0

    fun onSessionStarted(context: Context) {
        runBlocking {
            CemuDataStorage.markSavesDirty(context.applicationContext)
        }
        CemuSaveSyncManager.start(context.applicationContext)
        activeSessions.incrementAndGet()
    }

    /** [restarting]: Android only recreates the screen, the game goes on: nothing to sync. */
    fun onSessionStopped(context: Context, restarting: Boolean) {
        val remainingSessions = activeSessions.updateAndGet { count -> (count - 1).coerceAtLeast(0) }
        if (remainingSessions == 0 && !restarting) {
            // The process stays: the copy is made here, away from the main thread.
            val applicationContext = context.applicationContext
            Thread({ CemuSaveSyncManager.stopAndFlush(applicationContext) }, "SaveSync").start()
        }
    }

    /** Quitting: the saves are copied after the game's end, by [SaveSyncJob]. */
    fun onQuit(context: Context) {
        val applicationContext = context.applicationContext
        runBlocking {
            withTimeoutOrNull(1_000) { CemuDataStorage.markSavesDirty(applicationContext) }
        }
        SaveSyncJob.schedule(applicationContext)
    }
}
