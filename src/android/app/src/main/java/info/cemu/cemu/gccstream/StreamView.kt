// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import kotlin.math.ceil

/** A part of an image, from 0 to 1, y going down. */
data class Region(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/**
 * What one streamed device shows: the whole image, or the part of the TV of one player in a split
 * screen game. The halves do not have the shape of a screen: they are shown whole with black
 * bars, or zoomed to fill it.
 */
enum class StreamView(val id: Int, val part: Region) {
    FULL(0, Region(0f, 0f, 1f, 1f)),
    TOP_LEFT(1, Region(0f, 0f, 0.5f, 0.5f)),
    TOP_RIGHT(2, Region(0.5f, 0f, 1f, 0.5f)),
    BOTTOM_LEFT(3, Region(0f, 0.5f, 0.5f, 1f)),
    BOTTOM_RIGHT(4, Region(0.5f, 0.5f, 1f, 1f)),
    TOP(5, Region(0f, 0f, 1f, 0.5f)),
    BOTTOM(6, Region(0f, 0.5f, 1f, 1f)),
    LEFT(7, Region(0f, 0f, 0.5f, 1f)),
    RIGHT(8, Region(0.5f, 0f, 1f, 1f));

    /** Half of the TV: the only views where zooming changes something. */
    val isHalf get() = part.width != part.height

    /** The part of the game's image that is taken. */
    fun source(zoom: Boolean): Region {
        if (!zoom || !isHalf) return part
        // The middle of the half, in the shape of the screen.
        val side = minOf(part.width, part.height)
        val x = (part.left + part.right) / 2
        val y = (part.top + part.bottom) / 2
        return Region(x - side / 2, y - side / 2, x + side / 2, y + side / 2)
    }

    /** Where it goes on the device's screen; the rest is black. */
    fun target(zoom: Boolean): Region {
        if (zoom || !isHalf) return FULL.part
        val side = maxOf(part.width, part.height)
        val width = part.width / side
        val height = part.height / side
        return Region((1 - width) / 2, (1 - height) / 2, (1 + width) / 2, (1 + height) / 2)
    }

    /** Height the game's image needs, so that this view has every pixel of a [deviceHeight] image. */
    fun inputHeight(deviceHeight: Int, zoom: Boolean): Int =
        ceil(deviceHeight * target(zoom).height / source(zoom).height).toInt()

    /**
     * For NativeEmulation.setTvPart: what the console itself shows. [onPad] when its second screen
     * may be the one that shows the TV. 0 for the whole image.
     */
    fun toTvPart(zoom: Boolean, onPad: Boolean): Int {
        if (this == FULL) return 0
        val from = source(zoom)
        val edges = listOf(from.left, from.top, from.right, from.bottom)
        return edges.foldIndexed(0) { i, all, edge -> all or ((edge * 4).toInt() shl 4 * i) } or
            (if (isHalf && !zoom) TV_PART_KEEP_SHAPE else 0) or
            (if (onPad) TV_PART_ON_PAD else 0)
    }

    /** For CMD_VIEW. */
    fun toCommand(zoom: Boolean): Int = id or (if (zoom) ZOOM else 0)

    companion object {
        private const val ZOOM = 0x100
        private const val TV_PART_KEEP_SHAPE = 1 shl 16
        private const val TV_PART_ON_PAD = 1 shl 17

        fun ofCommand(value: Int): Pair<StreamView, Boolean> =
            (entries.firstOrNull { it.id == value and 0xFF } ?: FULL) to (value and ZOOM != 0)

        /** The quarter of this player (0-7) in most games for 3 or 4 players. Null from the fifth on. */
        fun quarterOf(player: Int): StreamView? =
            listOf(TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT).getOrNull(player)

        /** Size asked from Cemu for the game's image. Bigger than 1440p would only cost time. */
        fun inputSize(height: Int): Pair<Int, Int> = when {
            height <= 480 -> 848 to 480
            height <= 720 -> 1280 to 720
            height <= 960 -> 1696 to 960
            height <= 1080 -> 1920 to 1080
            else -> 2560 to 1440
        }
    }
}
