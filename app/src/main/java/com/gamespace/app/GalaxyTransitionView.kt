package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Full-screen black-hole power-wrap for opening the selected game's Swipe to Deploy page.
 * The clock is based on elapsedRealtime rather than platform property animators so Android's animator-scale
 * developer setting cannot silently shorten the requested five-second transition.
 */
class GalaxyTransitionView(context: Context, @Suppress("UNUSED_PARAMETER") gameName: String = "") : GLSurfaceView(context), GLSurfaceView.Renderer {

    companion object {
        private const val TAG = "GSBlackHoleWrap"
        const val TRANSITION_DURATION_MS = 5_000L
        private const val FRAME_INTERVAL_MS = 28L // ~35 FPS; shader surface is rendered at half resolution.
        private const val SURFACE_SCALE = 0.50f

        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
            }
        """

        // Fallback for older GLES2 drivers that reject the full ray-march shader.
        private const val FALLBACK_FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec2 resolution;
            uniform float time;
            uniform float progress;
            void main() {
                vec2 uv = (gl_FragCoord.xy - 0.5 * resolution.xy) / resolution.y;
                float r = length(vec2(uv.x, uv.y * 1.35));
                float fadeIn = smoothstep(0.01, 0.17, progress);
                float fadeOut = 1.0 - smoothstep(0.84, 1.0, progress);
                float orbit = 0.5 + 0.5 * sin(atan(uv.y, uv.x) * 7.0 - time * 2.8);
                float disk = exp(-abs(r - 0.145) * 62.0);
                float corona = exp(-abs(r - 0.205) * 32.0);
                float wrap = exp(-abs(r - mix(0.22, 0.92, progress)) * 48.0);
                vec3 warm = vec3(1.0, 0.035, 0.18);
                vec3 cool = vec3(0.08, 0.72, 1.0);
                vec3 color = vec3(0.003, 0.006, 0.016);
                color += mix(warm, cool, orbit) * (disk * 0.75 + corona * 0.16 + wrap * 0.25);
                color *= fadeIn * fadeOut;
                gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val rendererVertices: FloatBuffer = ByteBuffer.allocateDirect(4 * 2 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }

    @Volatile private var transitionProgress = 0f
    @Volatile private var animationSeconds = 0f
    @Volatile private var transitionRunning = false
    private var startedAtMs = 0L
    private var onFinished: (() -> Unit)? = null

    private var glProgram = 0
    private var positionHandle = -1
    private var resolutionHandle = -1
    private var timeHandle = -1
    private var progressHandle = -1
    private var surfaceWidth = 1
    private var surfaceHeight = 1

    private val frameTicker = object : Runnable {
        override fun run() {
            if (!transitionRunning) return
            val elapsed = (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(0L)
            transitionProgress = (elapsed.toFloat() / TRANSITION_DURATION_MS.toFloat()).coerceIn(0f, 1f)
            animationSeconds = elapsed / 1_000f
            requestRender()

            if (elapsed >= TRANSITION_DURATION_MS) {
                transitionRunning = false
                // The shader reaches a clean black frame at progress=1. Give SurfaceFlinger one
                // frame to present it before switching Activities, avoiding a Library flash.
                val completion = onFinished
                onFinished = null
                mainHandler.postDelayed({ completion?.invoke() }, FRAME_INTERVAL_MS)
            } else {
                mainHandler.postDelayed(this, FRAME_INTERVAL_MS)
            }
        }
    }

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 0, 16, 0)
        holder.setFormat(PixelFormat.OPAQUE)
        setZOrderOnTop(true)
        setPreserveEGLContextOnPause(true)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
        isClickable = true
        isFocusable = true
        setBackgroundColor(Color.BLACK)
    }

    fun start(onEnd: () -> Unit) {
        mainHandler.removeCallbacks(frameTicker)
        transitionRunning = false
        onFinished = onEnd
        transitionProgress = 0f
        animationSeconds = 0f
        startedAtMs = SystemClock.elapsedRealtime()
        transitionRunning = true
        super.onResume()
        requestRender()
        mainHandler.post(frameTicker)
    }

    fun stop() {
        transitionRunning = false
        mainHandler.removeCallbacks(frameTicker)
        onFinished = null
        try {
            super.onPause()
        } catch (_: RuntimeException) {
            // Safe when the host Activity is already tearing down the GL thread.
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 1 && h > 1) {
            // A half-resolution surface keeps the original mobile ray-march affordable on
            // lower-midrange phones, while SurfaceFlinger scales it over the full-size overlay.
            val renderWidth = (w * SURFACE_SCALE).toInt().coerceAtLeast(1)
            val renderHeight = (h * SURFACE_SCALE).toInt().coerceAtLeast(1)
            post { try { holder.setFixedSize(renderWidth, renderHeight) } catch (_: RuntimeException) { } }
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        val fragmentSource = try {
            context.resources.openRawResource(R.raw.blackhole_transition).bufferedReader().use { it.readText() }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to read black-hole transition shader", error)
            ""
        }
        glProgram = buildProgram(VERTEX_SHADER, fragmentSource)
        if (glProgram != 0) {
            positionHandle = GLES20.glGetAttribLocation(glProgram, "aPosition")
            resolutionHandle = GLES20.glGetUniformLocation(glProgram, "resolution")
            timeHandle = GLES20.glGetUniformLocation(glProgram, "time")
            progressHandle = GLES20.glGetUniformLocation(glProgram, "progress")
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (glProgram == 0 || positionHandle < 0) return

        GLES20.glUseProgram(glProgram)
        rendererVertices.position(0)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, rendererVertices)
        if (resolutionHandle >= 0) GLES20.glUniform2f(resolutionHandle, surfaceWidth.toFloat(), surfaceHeight.toFloat())
        if (timeHandle >= 0) GLES20.glUniform1f(timeHandle, animationSeconds)
        if (progressHandle >= 0) GLES20.glUniform1f(progressHandle, transitionProgress)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(positionHandle)
    }

    private fun buildProgram(vertexSource: String, fragmentSource: String): Int {
        if (fragmentSource.isBlank()) return 0
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        if (vertex == 0) return 0
        var fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        if (fragment == 0) {
            // Some older GLES2 drivers expose only mediump fragment precision.
            fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource.replace("precision highp float;", "precision mediump float;"))
        }
        if (fragment == 0) {
            Log.w(TAG, "Using lightweight fallback black-hole shader for this GPU")
            fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, FALLBACK_FRAGMENT_SHADER)
        }
        if (fragment == 0) {
            GLES20.glDeleteShader(vertex)
            return 0
        }
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        if (linked[0] == 0) {
            Log.e(TAG, "Black-hole shader link failed: ${GLES20.glGetProgramInfoLog(program)}")
            GLES20.glDeleteProgram(program)
            return 0
        }
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            Log.e(TAG, "Black-hole shader compile failed: ${GLES20.glGetShaderInfoLog(shader)}")
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
