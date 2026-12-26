// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import info.cemu.cemu.common.settings.OverlayInputConfig
import info.cemu.cemu.common.settings.getDefaultRectangle
import info.cemu.cemu.emulation.inputoverlay.OverlayDpad
import info.cemu.cemu.emulation.inputoverlay.inputs.DPad
import info.cemu.cemu.emulation.inputoverlay.inputs.Input
import info.cemu.cemu.emulation.inputoverlay.inputs.Joystick
import info.cemu.cemu.emulation.inputoverlay.inputs.RectangleButton
import info.cemu.cemu.emulation.inputoverlay.inputs.RoundButton
import info.cemu.cemu.emulation.inputoverlay.inputs.innerdrawing.TextButtonInnerDrawing

/** When the buttons are drawn on the screen of the device that plays. */
enum class TouchControlsMode { AUTOMATIC, ALWAYS, NEVER;
    fun isShown(hasController: Boolean) = this == ALWAYS || this == AUTOMATIC && !hasController

    companion object {
        fun of(saved: Int) = entries.getOrElse(saved) { AUTOMATIC }
    }
}

/**
 * The GamePad's buttons over the streamed image, for a phone without a controller. They send the
 * same keys and axes as a controller. A finger outside them still touches the GamePad's screen.
 */
@SuppressLint("ViewConstructor")
class ReceiverTouchControls(context: Context, private val listener: Listener) : View(context) {
    interface Listener {
        fun onButton(keyCode: Int, down: Boolean)

        /** [axis]: place in [StreamPads.STANDARD_AXES] of the stick's X; its Y is the next one. */
        fun onStick(axis: Int, x: Float, y: Float)

        /** Nothing is held any more. */
        fun onReleaseAll()

        /** A finger on the image, from 0 to 1; action 0 down, 1 move, 2 up. */
        fun onScreen(action: Int, x: Float, y: Float)

        fun onMenu()
    }

    private var inputs = emptyList<Input>()
    private var imageWidth = 16
    private var imageHeight = 9

    /** The finger that touches the image, or -1. */
    private var screenPointer = -1

    /** The image fills this view. */
    private var isStretched = false

    fun setImageSize(width: Int, height: Int, stretched: Boolean) {
        imageWidth = width
        imageHeight = height
        isStretched = stretched
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        releaseAll()
    }

    private fun build() {
        if (width == 0 || height == 0) return
        val density = resources.displayMetrics.densityDpi
        fun place(input: OverlayInputConfig) = getDefaultRectangle(input, width, height, density)
        fun round(input: OverlayInputConfig, text: String, keyCode: Int) =
            RoundButton(TextButtonInnerDrawing(text), { listener.onButton(keyCode, it) }, ALPHA, place(input))
        fun shoulder(input: OverlayInputConfig, text: String, keyCode: Int) =
            RectangleButton(TextButtonInnerDrawing(text), { listener.onButton(keyCode, it) }, ALPHA, place(input))
        fun stick(input: OverlayInputConfig, axis: Int) =
            Joystick(
                { x, y -> listener.onStick(axis, x, y) }, ALPHA,
                // Larger than over a game: these are the only sticks.
                place(input).apply { inset(-STICK_MARGIN_DP * density / 160, -STICK_MARGIN_DP * density / 160) },
            )
        val menuSize = MENU_SIZE_DP * density / 160
        inputs = listOf(
            round(OverlayInputConfig.BUTTON_A, "A", KeyEvent.KEYCODE_BUTTON_A),
            round(OverlayInputConfig.BUTTON_B, "B", KeyEvent.KEYCODE_BUTTON_B),
            round(OverlayInputConfig.BUTTON_X, "X", KeyEvent.KEYCODE_BUTTON_X),
            round(OverlayInputConfig.BUTTON_Y, "Y", KeyEvent.KEYCODE_BUTTON_Y),
            round(OverlayInputConfig.BUTTON_PLUS, "+", KeyEvent.KEYCODE_BUTTON_START),
            round(OverlayInputConfig.BUTTON_MINUS, "-", KeyEvent.KEYCODE_BUTTON_SELECT),
            round(OverlayInputConfig.BUTTON_L_STICK_CLICK, "L3", KeyEvent.KEYCODE_BUTTON_THUMBL),
            round(OverlayInputConfig.BUTTON_R_STICK_CLICK, "R3", KeyEvent.KEYCODE_BUTTON_THUMBR),
            shoulder(OverlayInputConfig.BUTTON_L, "L", KeyEvent.KEYCODE_BUTTON_L1),
            shoulder(OverlayInputConfig.BUTTON_R, "R", KeyEvent.KEYCODE_BUTTON_R1),
            shoulder(OverlayInputConfig.BUTTON_ZL, "ZL", KeyEvent.KEYCODE_BUTTON_L2),
            shoulder(OverlayInputConfig.BUTTON_ZR, "ZR", KeyEvent.KEYCODE_BUTTON_R2),
            DPad(::onDpad, ALPHA, place(OverlayInputConfig.DPAD)),
            stick(OverlayInputConfig.JOYSTICK_LEFT, 0),
            stick(OverlayInputConfig.JOYSTICK_RIGHT, 2),
            // On release: the menu covers this view, which would not see the finger leave.
            RoundButton(
                TextButtonInnerDrawing("≡"), { down -> if (!down) listener.onMenu() }, ALPHA,
                Rect((width - menuSize) / 2, menuSize / 4, (width + menuSize) / 2, menuSize / 4 + menuSize),
            ),
        )
    }

    private fun onDpad(direction: OverlayDpad, down: Boolean) = listener.onButton(
        when (direction) {
            OverlayDpad.DPAD_UP -> KeyEvent.KEYCODE_DPAD_UP
            OverlayDpad.DPAD_DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            OverlayDpad.DPAD_LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            OverlayDpad.DPAD_RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        },
        down,
    )

    /** Android took the fingers away without saying they left the screen (menu, call, app switch). */
    fun releaseAll() {
        if (screenPointer != -1) listener.onScreen(2, 0f, 0f)
        screenPointer = -1
        listener.onReleaseAll()
        build()
        invalidate()
    }

    fun isOnControl(x: Float, y: Float) = inputs.any { it.isInside(x, y) }

    private fun toScreen(action: Int, x: Float, y: Float) {
        val (ix, iy) = pointOnImage(
            x, y, width, height, if (isStretched) width else imageWidth, if (isStretched) height else imageHeight,
        )
        listener.onScreen(action, ix, iy)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
            releaseAll()
            return true
        }
        val index = event.actionIndex
        val changed = inputs.map { it.onTouch(event) }.any { it }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                if (!isOnControl(event.getX(index), event.getY(index)) && screenPointer == -1) {
                    screenPointer = event.getPointerId(index)
                    toScreen(0, event.getX(index), event.getY(index))
                }
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(screenPointer)
                if (screenPointer != -1 && i >= 0) toScreen(1, event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                if (event.getPointerId(index) == screenPointer) {
                    toScreen(2, event.getX(index), event.getY(index))
                    screenPointer = -1
                }
        }
        if (changed) invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        inputs.forEach { it.draw(canvas) }
    }

    override fun onDetachedFromWindow() {
        listener.onReleaseAll()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val ALPHA = 110
        private const val MENU_SIZE_DP = 40
        private const val STICK_MARGIN_DP = 14

        /** Place on the image (0 to 1) of a point of the view, where the image is centred and whole. */
        fun pointOnImage(
            x: Float, y: Float, viewWidth: Int, viewHeight: Int, imageWidth: Int, imageHeight: Int,
        ): Pair<Float, Float> {
            val scale = minOf(viewWidth.toFloat() / imageWidth, viewHeight.toFloat() / imageHeight)
            val w = imageWidth * scale
            val h = imageHeight * scale
            return ((x - (viewWidth - w) / 2) / w).coerceIn(0f, 1f) to
                ((y - (viewHeight - h) / 2) / h).coerceIn(0f, 1f)
        }

        /** A real controller, built in or connected. */
        fun hasController(): Boolean = InputDevice.getDeviceIds().toList().mapNotNull(InputDevice::getDevice).any {
            !it.isVirtual && it.supportsSource(InputDevice.SOURCE_GAMEPAD) &&
                it.hasKeys(KeyEvent.KEYCODE_BUTTON_A).first()
        }
    }
}
