// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.games.pictures

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import info.cemu.cemu.games.pictures.ScreenScraper.objects
import info.cemu.cemu.nativeinterface.NativeGameTitles
import info.cemu.cemu.nativeinterface.NativeGameTitles.Game
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

/** What stands for a game in the list. [media]: ScreenScraper's name for the picture. */
enum class GamePicture(val media: String?) { ICON(null), BOX("box-2D"), BOX_3D("box-3D") }

/**
 * The games' boxes, downloaded once from ScreenScraper.fr and kept on the device. Nothing is asked
 * until the user chooses to show boxes. One game at a time: that is what ScreenScraper allows.
 */
object GamePictures {
    private const val TAG = "GamePictures"
    private const val WIDTH = 480
    private const val HEIGHT = 680
    private const val ASK_AGAIN_AFTER_MS = 7L * 24 * 60 * 60 * 1000

    val isAvailable get() = ScreenScraper.isAvailable

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val oneAtATime = Mutex()
    private val pictures = mutableStateMapOf<String, ImageBitmap>()
    private val asked = HashSet<String>()

    /** Keys of [pictures], the oldest first: a big library must not fill the memory. */
    private val shown = ArrayDeque<String>()
    private const val MAX_SHOWN = 60

    /** ScreenScraper refuses to answer (daily limit, closed): nothing more until the next launch. */
    var isRefused by mutableStateOf(false)
        private set

    private fun key(game: Game, picture: GamePicture) = "%016x-%s".format(game.titleId, picture.media)

    /** The picture, or null while it is not there: call [load] to get it. */
    fun get(game: Game, picture: GamePicture): ImageBitmap? =
        if (picture.media == null) null else pictures[key(game, picture)]

    fun load(context: Context, game: Game, picture: GamePicture) {
        if (picture.media == null) return
        val key = key(game, picture)
        synchronized(asked) { if (!asked.add(key)) return }
        val folder = File(context.applicationContext.filesDir, "game_pictures")
        scope.launch {
            if (show(key, File(folder, "$key.png"))) return@launch
            if (!isAvailable) return@launch
            oneAtATime.withLock {
                if (isRefused) return@withLock
                try {
                    folder.mkdirs()
                    download(game, folder)
                    show(key, File(folder, "$key.png"))
                } catch (e: ScreenScraper.Refused) {
                    Log.w(TAG, "ScreenScraper refused: ${e.code}")
                    isRefused = true
                } catch (e: IOException) {
                    // No network: another try the next time the game is shown.
                    Log.w(TAG, "no picture: ${e.javaClass.simpleName}")
                    synchronized(asked) { asked.remove(key) }
                }
            }
        }
    }

    private fun show(key: String, file: File): Boolean {
        if (!file.isFile) return false
        val bitmap = BitmapFactory.decodeFile(file.path) ?: return false
        pictures[key] = bitmap.asImageBitmap()
        synchronized(asked) {
            shown.remove(key)
            shown.addLast(key)
            while (shown.size > MAX_SHOWN) {
                val old = shown.removeFirst()
                pictures.remove(old)
                // Read again from the storage when the list comes back to it.
                asked.remove(old)
            }
        }
        return true
    }

    /** Both kinds of box at once: one search is enough for them. */
    private fun download(game: Game, folder: File) {
        val missing = File(folder, "%016x.missing".format(game.titleId))
        if (System.currentTimeMillis() - missing.lastModified() < ASK_AGAIN_AFTER_MS) return
        val kinds = GamePicture.entries.filter { it.media != null && !File(folder, key(game, it) + ".png").isFile }
        if (kinds.isEmpty()) return

        val info = NativeGameTitles.getTitleSearchInfo(game.titleId)
        val names = (info.drop(1) + listOfNotNull(game.name)).filter { it.isNotBlank() }.distinct()
        val medias = ScreenScraper.findGame(info.firstOrNull().orEmpty(), names)?.objects().orEmpty()
        for (kind in kinds) {
            val media = medias.filter { it.optString("type") == kind.media }
                .minByOrNull { regionRank(it.optString("region"), game.region) } ?: continue
            val data = ScreenScraper.picture(media.optString("url"), WIDTH, HEIGHT) ?: continue
            if (BitmapFactory.decodeByteArray(data, 0, data.size) == null) continue
            // Written aside first: a cut download must not leave half a picture.
            val part = File(folder, key(game, kind) + ".part")
            part.writeBytes(data)
            part.renameTo(File(folder, key(game, kind) + ".png"))
        }
        // Not there, or not all: not asked again at every launch.
        if (kinds.any { !File(folder, key(game, it) + ".png").isFile }) missing.writeText("")
        Log.i(TAG, "%016x: %d picture(s) found".format(game.titleId, medias.size))
    }

    /** The box of the game's own region first (Cemu: 1 Japan, 2 USA, 4 Europe). */
    private fun regionRank(region: String, gameRegion: Int): Int {
        val wanted = when {
            gameRegion and 4 != 0 -> listOf("eu", "wor", "us", "jp")
            gameRegion and 2 != 0 -> listOf("us", "wor", "eu", "jp")
            else -> listOf("jp", "wor", "us", "eu")
        }
        return wanted.indexOf(region).let { if (it < 0) wanted.size else it }
    }
}
