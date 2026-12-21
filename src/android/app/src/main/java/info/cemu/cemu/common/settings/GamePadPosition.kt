package info.cemu.cemu.common.settings

enum class GamePadPosition {
    ABOVE,
    BELOW,
    LEFT,
    RIGHT,

    /** CemuDS-gcc: the GamePad screen is not shown here, it is streamed to another device. */
    STREAM_OUT;

    fun isVertical() = this == ABOVE || this == BELOW
    fun appearsAfterTV() = this == BELOW || this == RIGHT
}