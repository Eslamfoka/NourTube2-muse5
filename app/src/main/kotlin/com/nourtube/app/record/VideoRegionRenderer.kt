package com.nourtube.app.record

import android.graphics.Rect
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Crops a [android.media.projection.MediaProjection] screen mirror down to a chosen on-screen
 * region -- the player page's video surface -- while a screen recording is running, so a recording
 * started from a player page contains ONLY the playing video, not the surrounding app UI.
 *
 * MediaProjection has no crop API: its [android.hardware.display.VirtualDisplay] always mirrors the
 * whole display. The standard way to crop is to point the virtual display at a [SurfaceTexture]
 * instead of the encoder directly, then re-render each frame through OpenGL with a crop transform
 * onto the encoder's input surface (the approach grafika's samples established). GPU-side, no CPU
 * frame copies, and the encoder/muxer/audio pipeline downstream is untouched.
 *
 * The crop rect is re-read from [cropRectProvider] on EVERY frame, so rotating to fullscreen (or
 * back) mid-recording keeps the crop on the video as the surface moves. A null rect renders the
 * full mirror uncropped.
 *
 * Texture-space mapping (the one thing no unit test can prove -- marked for on-device verification):
 * [SurfaceTexture.getTransformMatrix]'s input space is "standard GL quad coordinates", where a
 * fullscreen quad with texcoords (0,0) at the bottom-left vertex renders the image upright. In that
 * input space u runs left->right across the displayed image and v runs BOTTOM->TOP (v=0 is the
 * bottom of the upright image), so a display-space rect (origin top-left, y down) maps to
 * u = left/W..right/W, v = 1-bottom/H .. 1-top/H. If a device shows the crop region vertically
 * mirrored, that mapping is the one line to revisit.
 */
class VideoRegionRenderer(
    /** The video encoder's input surface -- frames are rendered into this. */
    encoderSurface: Surface,
    /** Encoder output size in px (the cropped recording's dimensions). */
    private val outputWidth: Int,
    private val outputHeight: Int,
    /** Size the virtual display renders the full-screen mirror at (the SurfaceTexture's buffer). */
    private val textureWidth: Int,
    private val textureHeight: Int,
    /** Real display size in px at recording start; [cropRectProvider] rects are in this space. */
    private val displayWidth: Int,
    private val displayHeight: Int,
    /** Current on-screen video-surface bounds in display px; null = render the full mirror. */
    private val cropRectProvider: () -> Rect?,
) {
    private val encoderSurface: Surface = encoderSurface

    /** Surface the virtual display should mirror into. Valid after [start] returns. */
    var inputSurface: Surface? = null
        private set

    private val thread = HandlerThread("video-region-renderer")
    private var handler: Handler? = null

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var oesTextureId = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var setupError: Throwable? = null

    @Volatile
    private var released = false

    private val stMatrix = FloatArray(16)
    private val cropMatrix = FloatArray(16)
    private val texMatrix = FloatArray(16)
    private val identityMvp = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    /** Sets up EGL/GL on the renderer's own thread and returns the virtual-display target surface. */
    fun start(): Surface {
        thread.start()
        val h = Handler(thread.looper)
        handler = h
        val latch = CountDownLatch(1)
        h.post {
            try {
                setUpGl()
            } catch (t: Throwable) {
                setupError = t
                runCatching { releaseGl() }
            } finally {
                latch.countDown()
            }
        }
        latch.await(5, TimeUnit.SECONDS)
        setupError?.let { throw IllegalStateException("VideoRegionRenderer GL setup failed", it) }
        return inputSurface ?: throw IllegalStateException("VideoRegionRenderer produced no input surface")
    }

    /** Stops rendering and releases every GL resource. Safe to call more than once. */
    fun release() {
        if (released) return
        released = true
        handler?.post { releaseGl() }
        thread.quitSafely()
    }

    // ---- GL (all on the renderer thread) ----

    private fun setUpGl() {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) error("eglGetDisplay failed")
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) error("eglInitialize failed")
        eglDisplay = display

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] < 1) {
            error("eglChooseConfig failed")
        }
        eglContext = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        if (eglContext == null || eglContext == EGL14.EGL_NO_CONTEXT) error("eglCreateContext failed")
        eglSurface = EGL14.eglCreateWindowSurface(display, configs[0], encoderSurface, intArrayOf(EGL14.EGL_NONE), 0)
        if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) error("eglCreateWindowSurface failed")
        if (!EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext)) error("eglMakeCurrent failed")

        program = buildProgram()
        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        oesTextureId = texIds[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val st = SurfaceTexture(oesTextureId)
        st.setDefaultBufferSize(textureWidth, textureHeight)
        st.setOnFrameAvailableListener({ drawFrame(it) }, handler)
        surfaceTexture = st
        inputSurface = Surface(st)
    }

    private fun drawFrame(st: SurfaceTexture) {
        if (released) return
        val display = eglDisplay
        val surface = eglSurface
        if (display == EGL14.EGL_NO_DISPLAY || surface == EGL14.EGL_NO_SURFACE) return

        st.updateTexImage()
        st.getTransformMatrix(stMatrix)

        // Crop transform in the transform-matrix input space (see the class doc for the axis
        // convention), composed BEFORE the SurfaceTexture matrix: tex = ST * Crop * quad.
        val rect = cropRectProvider()
        cropUvMatrix(rect, displayWidth, displayHeight, cropMatrix)
        Matrix.multiplyMM(texMatrix, 0, stMatrix, 0, cropMatrix, 0)

        GLES20.glViewport(0, 0, outputWidth, outputHeight)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)

        val aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        val aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        val uMvp = GLES20.glGetUniformLocation(program, "uMVPMatrix")
        val uTex = GLES20.glGetUniformLocation(program, "uTexMatrix")

        GLES20.glEnableVertexAttribArray(aPosition)
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, QUAD_POSITIONS)
        GLES20.glEnableVertexAttribArray(aTexCoord)
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 0, QUAD_TEXCOORDS)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, identityMvp, 0)
        GLES20.glUniformMatrix4fv(uTex, 1, false, texMatrix, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "sTexture"), 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPosition)
        GLES20.glDisableVertexAttribArray(aTexCoord)

        // Timestamp the frame with the display's own clock so the encoder/muxer see the same
        // timebase the direct virtual-display path would have produced.
        EGLExt.eglPresentationTimeANDROID(display, surface, st.timestamp)
        EGL14.eglSwapBuffers(display, surface)
    }

    private fun buildProgram(): Int {
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vertex)
        GLES20.glAttachShader(p, fragment)
        GLES20.glLinkProgram(p)
        val status = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] != GLES20.GL_TRUE) {
            val log = GLES20.glGetProgramInfoLog(p)
            GLES20.glDeleteProgram(p)
            error("program link failed: $log")
        }
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        return p
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] != GLES20.GL_TRUE) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            error("shader compile failed: $log")
        }
        return shader
    }

    private fun releaseGl() {
        surfaceTexture?.setOnFrameAvailableListener(null)
        surfaceTexture?.release()
        surfaceTexture = null
        inputSurface?.release()
        inputSurface = null
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglContext = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
        if (program != 0) runCatching { GLES20.glDeleteProgram(program) }
        program = 0
        oesTextureId = 0
    }

    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142

        private val QUAD_POSITIONS = floatBufferOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f,
        )
        private val QUAD_TEXCOORDS = floatBufferOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f,
        )

        private const val VERTEX_SHADER = """
uniform mat4 uMVPMatrix;
uniform mat4 uTexMatrix;
attribute vec4 aPosition;
attribute vec4 aTexCoord;
varying vec2 vTexCoord;
void main() {
    gl_Position = uMVPMatrix * aPosition;
    vTexCoord = (uTexMatrix * aTexCoord).xy;
}
"""

        private const val FRAGMENT_SHADER = """
#extension GL_OES_EGL_image_external : require
precision mediump float;
varying vec2 vTexCoord;
uniform samplerExternalOES sTexture;
void main() {
    gl_FragColor = texture2D(sTexture, vTexCoord);
}
"""

        private fun floatBufferOf(vararg values: Float): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(values); position(0) }

        /**
         * Pure rect -> UV-region mapping behind [cropUvMatrix], returned as
         * `[u0, v0, u1 - u0, v1 - v0]` (origin + size), or null when there is nothing to crop
         * (null/degenerate rect or bad display size). Kept framework-free so the unit tests can
         * exercise it on the JVM.
         *
         * Axis convention: [android.graphics.SurfaceTexture.getTransformMatrix]'s input space has
         * v running bottom-to-top over the upright image, so a display-space (top-left origin)
         * rect maps to v = 1-bottom/H .. 1-top/H. See the class doc.
         */
        fun cropUvRegion(rect: Rect?, displayWidth: Int, displayHeight: Int): FloatArray? {
            if (rect == null || displayWidth <= 0 || displayHeight <= 0) return null
            val left = rect.left.coerceIn(0, displayWidth)
            val right = rect.right.coerceIn(0, displayWidth)
            val top = rect.top.coerceIn(0, displayHeight)
            val bottom = rect.bottom.coerceIn(0, displayHeight)
            return cropUvRegionInts(left, top, right, bottom, displayWidth, displayHeight)
        }

        /** Int-parameter core of [cropUvRegion] so plain-JVM unit tests can exercise the math. */
        fun cropUvRegionInts(
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
            displayWidth: Int,
            displayHeight: Int,
        ): FloatArray? {
            if (displayWidth <= 0 || displayHeight <= 0) return null
            // Clamp here too, not only in cropUvRegion: callers through cropUvRegion already pass
            // clamped values (so this changes nothing on real paths), and the JVM tests exercise
            // this core directly with out-of-bounds rects.
            val cl = left.coerceIn(0, displayWidth)
            val cr = right.coerceIn(0, displayWidth)
            val ct = top.coerceIn(0, displayHeight)
            val cb = bottom.coerceIn(0, displayHeight)
            if (cr - cl < 2 || cb - ct < 2) return null
            val u0 = cl.toFloat() / displayWidth
            val u1 = cr.toFloat() / displayWidth
            val v0 = 1f - cb.toFloat() / displayHeight
            val v1 = 1f - ct.toFloat() / displayHeight
            return floatArrayOf(u0, v0, u1 - u0, v1 - v0)
        }

        /** Applies [cropUvRegion]'s result as the translate+scale crop matrix; identity = no crop. */
        fun cropUvMatrix(rect: Rect?, displayWidth: Int, displayHeight: Int, out: FloatArray) {
            Matrix.setIdentityM(out, 0)
            val region = cropUvRegion(rect, displayWidth, displayHeight) ?: return
            Matrix.translateM(out, 0, region[0], region[1], 0f)
            Matrix.scaleM(out, 0, region[2], region[3], 1f)
        }
    }
}
