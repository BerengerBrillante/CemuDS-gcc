// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.games.pictures

import info.cemu.cemu.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * ScreenScraper.fr: finds a Wii U game and downloads its pictures. The app's own access comes from
 * the build (BuildConfig, never in the source code); without it, [isAvailable] is false.
 *
 * Its answers and picture addresses contain that access: they are never logged.
 */
internal object ScreenScraper {
    class Refused(val code: Int) : IOException("refused: $code")

    private const val API = "https://api.screenscraper.fr/api2/"
    private const val WII_U = "18"
    private const val APP = "CemuDS"
    private const val MAX_ANSWER = 16 * 1024 * 1024

    // Kept out of plain sight in the APK, as ScreenScraper asks; not a real protection.
    private fun reveal(hidden: String): String {
        val key = BuildConfig.APPLICATION_ID.substringBefore(".debug")
        return hidden.chunked(2)
            .mapIndexed { i, hex -> (hex.toInt(16) xor key[i % key.length].code).toChar() }
            .joinToString("")
    }

    val isAvailable: Boolean
        get() = BuildConfig.SCREENSCRAPER_ID.isNotEmpty() && BuildConfig.SCREENSCRAPER_KEY.isNotEmpty()

    /** The game's pictures, or null when ScreenScraper does not know the game. */
    fun findGame(serial: String, names: List<String>): JSONArray? {
        for (name in names.ifEmpty { listOf("") }) {
            val file = name.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim()
            if (serial.isEmpty() && file.isEmpty()) continue
            val answer = ask(
                "jeuInfos.php",
                "romtype" to "rom",
                "serialnum" to serial,
                "romnom" to "$file.wua",
            ) ?: continue
            answer.optJSONObject("jeu")?.optJSONArray("medias")?.let { return it }
        }
        for (name in names) {
            for (query in queries(name)) {
                val games = ask("jeuRecherche.php", "recherche" to query)?.optJSONArray("jeux") ?: continue
                val best = games.objects().maxByOrNull { likeness(name, it) } ?: continue
                if (likeness(name, best) >= 0.5) return best.optJSONArray("medias")
            }
        }
        return null
    }

    /** The whole name, then its first and its last two words: the search wants an exact piece. */
    private fun queries(name: String): List<String> {
        val words = name.split(Regex("[\\s:–-]+")).filter { it.isNotEmpty() && !it.equals("the", true) }
        return if (words.size <= 2) listOf(name)
        else listOf(name, words.take(2).joinToString(" "), words.takeLast(2).joinToString(" "))
    }

    private val COMMON_WORDS = setOf("the", "a", "an", "of", "and", "at", "edition")

    private fun words(text: String): Set<String> =
        Regex("[\\p{L}\\p{N}]+").findAll(text.replace("&#x26;", " ").replace("&amp;", " ").replace("'", "").lowercase())
            .map { it.value }.toSet() - COMMON_WORDS

    private fun likeness(name: String, game: JSONObject): Double =
        game.optJSONArray("noms")?.objects()?.maxOfOrNull {
            val a = words(name)
            val b = words(it.optString("text"))
            (a intersect b).size.toDouble() / (a union b).size.coerceAtLeast(1)
        } ?: 0.0

    fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

    private fun ask(page: String, vararg parameters: Pair<String, String>): JSONObject? {
        val all = listOf(
            "devid" to reveal(BuildConfig.SCREENSCRAPER_ID),
            "devpassword" to reveal(BuildConfig.SCREENSCRAPER_KEY),
            "softname" to APP,
            "output" to "json",
            "systemeid" to WII_U,
        ) + parameters
        val body = get(API + page + "?" + all.joinToString("&") { (k, v) -> "$k=${encode(v)}" }) ?: return null
        return try {
            JSONObject(String(body, Charsets.UTF_8)).optJSONObject("response")
        } catch (_: org.json.JSONException) {
            null
        }
    }

    /** One of the addresses given by [findGame], reduced to the size asked. */
    fun picture(url: String, maxWidth: Int, maxHeight: Int): ByteArray? {
        if (!url.startsWith("https://")) return null
        val host = URL(url).host
        if (host != "screenscraper.fr" && !host.endsWith(".screenscraper.fr")) return null
        return get("$url&maxwidth=$maxWidth&maxheight=$maxHeight")
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val block = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(block)
            if (n < 0) return out.toByteArray()
            out.write(block, 0, n)
            if (out.size() > MAX_ANSWER) throw IOException("answer too long")
        }
    }

    /** Null: not found. [Refused]: closed, or the daily limit is reached. */
    private fun get(address: String): ByteArray? {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", APP)
            return when (val code = connection.responseCode) {
                200 -> connection.inputStream.use(::readLimited)
                400, 404 -> null
                else -> throw Refused(code)
            }
        } finally {
            connection.disconnect()
        }
    }
}
