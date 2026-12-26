// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.games.list

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The picture of the game in the middle, blurred behind the carousel. It is blurred once, very small, and
 * enlarged by the screen: this costs nothing while the games move, and works on every Android version.
 */
@Composable
fun CarouselBackdrop(picture: () -> ImageBitmap?) {
    val wanted = picture()
    var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(wanted) {
        // Not one for each game that only goes by.
        if (shown != null) delay(200)
        shown = wanted?.let { withContext(Dispatchers.Default) { runCatching { blurred(it) }.getOrNull() } }
    }
    val base = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize()) {
        Crossfade(targetState = shown, animationSpec = tween(700), label = "backdrop") { image ->
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        // The theme's colour over it: the name stays readable, and there is no edge under the search bar.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to base,
                    0.25f to base.copy(alpha = 0.25f),
                    0.65f to base.copy(alpha = 0.25f),
                    1f to base.copy(alpha = 0.75f),
                ),
            ),
        )
    }
}

private const val WIDTH = 96
private const val HEIGHT = 80

private fun blurred(picture: ImageBitmap): ImageBitmap {
    val source = picture.asAndroidBitmap()
    // Without the Wii U band at the top of the boxes, nor the empty corners of the 3D ones.
    val part = Rect(source.width / 8, source.height / 5, source.width * 7 / 8, source.height * 17 / 20)
    // A blur mixes the colours towards grey: brighter ones first.
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.6f) })
    // In two steps: at once, most of the picture would be skipped.
    val half = Bitmap.createBitmap(WIDTH * 2, HEIGHT * 2, Bitmap.Config.ARGB_8888)
    Canvas(half).run {
        drawColor(Color.BLACK)
        drawBitmap(source, part, Rect(0, 0, half.width, half.height), paint)
    }
    val small = Bitmap.createScaledBitmap(half, WIDTH, HEIGHT, true)
    val pixels = IntArray(WIDTH * HEIGHT)
    small.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
    val result = Bitmap.createBitmap(blur(pixels, WIDTH, HEIGHT, 4), WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    return result.asImageBitmap()
}

/** Three averages in a row, each way: close to a true (Gaussian) blur. The pixels are opaque. */
internal fun blur(pixels: IntArray, width: Int, height: Int, radius: Int): IntArray {
    var from = pixels
    repeat(3) {
        from = average(from, width, height, radius, 1, 0)
        from = average(from, width, height, radius, 0, 1)
    }
    return from
}

private fun average(from: IntArray, width: Int, height: Int, radius: Int, dx: Int, dy: Int): IntArray {
    val count = 2 * radius + 1
    return IntArray(from.size) { i ->
        var r = 0
        var g = 0
        var b = 0
        for (k in -radius..radius) {
            val x = (i % width + k * dx).coerceIn(0, width - 1)
            val y = (i / width + k * dy).coerceIn(0, height - 1)
            val p = from[y * width + x]
            r += p shr 16 and 0xFF
            g += p shr 8 and 0xFF
            b += p and 0xFF
        }
        fun mean(sum: Int) = (sum + count / 2) / count
        (0xFF shl 24) or (mean(r) shl 16) or (mean(g) shl 8) or mean(b)
    }
}
