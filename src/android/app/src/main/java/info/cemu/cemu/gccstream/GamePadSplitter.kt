// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Gives each streamed device its own image. Cemu draws its GamePad window into [Input.surface];
 * the part each device shows is then drawn on the GPU into that device's own encoder, at its own
 * size. All the drawing is done on one thread.
 *
 * [onInput] gives the surface Cemu must draw into, when it changes: call its last parameter once
 * Cemu has left the one before.
 */
class GamePadSplitter(
    private val onInput: (GamePadSplitter, Input, () -> Unit) -> Unit,
) {
    class Input(val surface: Surface, val width: Int, val height: Int)

    /** One device's image. */
    inner class Output internal constructor(
        val encoder: GamePadEncoder,
        internal var view: StreamView,
        internal var zoom: Boolean,
    ) {
        internal var window: EGLSurface? = null
        internal var colors = StreamColors()
        private val released = AtomicBoolean(false)

        fun setView(newView: StreamView, newZoom: Boolean) {
            post {
                view = newView
                zoom = newZoom
                updateInput()
                draw()
            }
        }

        fun setColors(newColors: StreamColors) {
            post {
                colors = newColors
                draw()
            }
        }

        fun close() {
            // Once the thread has ended, only the encoder can still be there.
            if (!post { closeOutput(this) }) releaseEncoder()
        }

        internal fun releaseEncoder() {
            if (released.getAndSet(true)) return
            // It waits for the encoder's own thread.
            Thread({ encoder.release() }, "GamePadStream-release").start()
        }
    }

    private class Source(val texture: Int, val stream: SurfaceTexture, val input: Input) {
        var waiting = 0
        val matrix = FloatArray(16)
    }

    private val thread = HandlerThread("GamePadSplitter").apply { start() }
    private val handler = Handler(thread.looper)

    // Everything below belongs to the thread.
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private lateinit var config: EGLConfig
    private var program = 0
    private val outputs = ArrayList<Output>()

    /** Shown now; [next] takes its place with its first image. */
    private var current: Source? = null
    private var next: Source? = null
    private var isDrawPosted = false

    /** What Cemu must draw into, once a device is there. */
    @Volatile
    var input: Input? = null
        private set

    init {
        var error: Exception? = null
        val ready = CountDownLatch(1)
        handler.post {
            try {
                startGl()
            } catch (e: Exception) {
                error = e
            }
            ready.countDown()
        }
        ready.await()
        error?.let {
            thread.quitSafely()
            throw it
        }
    }

    /** False if the thread has ended. */
    private fun post(action: () -> Unit): Boolean =
        handler.post {
            try {
                action()
            } catch (e: RuntimeException) {
                Log.w(TAG, "image not drawn: $e")
            }
        }

    /** Throws if this console cannot encode one more image of this size. */
    fun open(
        width: Int,
        height: Int,
        bitRate: Int,
        view: StreamView,
        zoom: Boolean,
        onFrame: (GamePadEncoder, ByteArray, Boolean, Boolean, Long) -> Unit,
    ): Output {
        val output = Output(
            GamePadEncoder(width, height, bitRate, GamePadStreamSettings.FRAME_RATE, onFrame), view, zoom,
        )
        post {
            val window = EGL14.eglCreateWindowSurface(
                display, config, output.encoder.inputSurface, intArrayOf(EGL14.EGL_NONE), 0,
            )
            check(window != null && window != EGL14.EGL_NO_SURFACE) { "no window for the encoder" }
            output.window = window
            outputs += output
            updateInput()
            // A still image is not sent again by Cemu.
            draw()
        }
        return output
    }

    /** Cemu must have left [input] before. */
    fun release() {
        post {
            outputs.toList().forEach(::closeOutput)
            listOfNotNull(current, next).distinct().forEach(::releaseSource)
            current = null
            next = null
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, idle)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
        }
        thread.quitSafely()
    }

    private fun closeOutput(output: Output) {
        outputs -= output
        output.window?.let {
            EGL14.eglMakeCurrent(display, idle, idle, context)
            EGL14.eglDestroySurface(display, it)
        }
        output.window = null
        output.releaseEncoder()
    }

    // ---- Cemu's image ----

    private fun updateInput() {
        val needed = outputs.maxOfOrNull { it.view.inputHeight(it.encoder.height, it.zoom) } ?: return
        val (width, height) = StreamView.inputSize(needed)
        val last = next ?: current
        if (last != null && last.input.height == height) return

        val texture = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        for (filter in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) {
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, filter, GLES20.GL_LINEAR)
        }
        for (wrap in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) {
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, wrap, GLES20.GL_CLAMP_TO_EDGE)
        }
        val stream = SurfaceTexture(texture)
        stream.setDefaultBufferSize(width, height)
        val source = Source(texture, stream, Input(Surface(stream), width, height))
        stream.setOnFrameAvailableListener({ onImage(source) }, handler)
        // [last] may never have shown an image: it is then only released.
        next = source
        input = source.input
        Log.i(TAG, "game image: $width x $height for ${outputs.size} device(s)")
        onInput(this, source.input) {
            post {
                if (last != null) {
                    if (current === last) current = null
                    releaseSource(last)
                }
            }
        }
    }

    private fun releaseSource(source: Source) {
        source.stream.setOnFrameAvailableListener(null)
        source.input.surface.release()
        source.stream.release()
        GLES20.glDeleteTextures(1, intArrayOf(source.texture), 0)
    }

    private fun onImage(source: Source) {
        source.waiting++
        if (isDrawPosted) return
        isDrawPosted = true
        post {
            isDrawPosted = false
            next?.let {
                if (it.waiting > 0) {
                    // The one before is released when Cemu has left it.
                    current = it
                    next = null
                }
            }
            val shown = current ?: return@post
            if (shown.waiting == 0) return@post
            // Each image must be taken, or Cemu would wait; only the last one is drawn.
            while (shown.waiting > 0) {
                shown.waiting--
                shown.stream.updateTexImage()
            }
            shown.stream.getTransformMatrix(shown.matrix)
            draw()
        }
    }

    // ---- Drawing ----

    private fun draw() {
        val source = current ?: return
        outputs.forEach { output ->
            val window = output.window ?: return@forEach
            if (!EGL14.eglMakeCurrent(display, window, window, context)) return@forEach
            GLES20.glViewport(0, 0, output.encoder.width, output.encoder.height)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(program)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, source.texture)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "matrix"), 1, false, source.matrix, 0)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "saturation"), output.colors.saturation / 100f)
            GLES20.glUniform3fv(GLES20.glGetUniformLocation(program, "gains"), 1, output.colors.gains(), 0)
            val from = output.view.source(output.zoom)
            val to = output.view.target(output.zoom)
            // OpenGL's y goes up.
            attribute("position", to.left * 2 - 1, 1 - to.bottom * 2, to.right * 2 - 1, 1 - to.top * 2)
            attribute("place", from.left, 1 - from.bottom, from.right, 1 - from.top)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(display, window, System.nanoTime())
            EGL14.eglSwapBuffers(display, window)
        }
        EGL14.eglMakeCurrent(display, idle, idle, context)
    }

    private val corners: FloatBuffer =
        ByteBuffer.allocateDirect(2 * 8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private fun attribute(name: String, left: Float, bottom: Float, right: Float, top: Float) {
        // Both attributes stay in memory until the drawing.
        val start = if (name == "position") 0 else 8
        corners.position(start)
        corners.put(floatArrayOf(left, bottom, right, bottom, left, top, right, top))
        corners.position(start)
        val location = GLES20.glGetAttribLocation(program, name)
        GLES20.glEnableVertexAttribArray(location)
        GLES20.glVertexAttribPointer(location, 2, GLES20.GL_FLOAT, false, 0, corners)
    }

    private fun startGl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "no EGL" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        EGL14.eglChooseConfig(
            display,
            intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGLExt.EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE,
            ),
            0, configs, 0, 1, count, 0,
        )
        config = checkNotNull(configs[0]) { "no EGL configuration" }
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        idle = EGL14.eglCreatePbufferSurface(
            display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
        )
        check(EGL14.eglMakeCurrent(display, idle, idle, context)) { "no OpenGL" }

        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, VERTEX))
        GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT))
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] != 0) { "OpenGL program: " + GLES20.glGetProgramInfoLog(program) }
        GLES20.glClearColor(0f, 0f, 0f, 1f)
    }

    private fun shader(type: Int, text: String): Int = GLES20.glCreateShader(type).also {
        GLES20.glShaderSource(it, text)
        GLES20.glCompileShader(it)
    }

    private companion object {
        const val TAG = "GamePadStream"

        const val VERTEX = """
            attribute vec4 position;
            attribute vec4 place;
            uniform mat4 matrix;
            varying vec2 spot;
            void main() {
                gl_Position = position;
                spot = (matrix * place).xy;
            }
        """

        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES image;
            uniform float saturation;
            uniform vec3 gains;
            varying vec2 spot;
            void main() {
                vec3 color = texture2D(image, spot).rgb;
                float grey = dot(color, vec3(0.2126, 0.7152, 0.0722));
                gl_FragColor = vec4(clamp(mix(vec3(grey), color, saturation) * gains, 0.0, 1.0), 1.0);
            }
        """
    }
}
