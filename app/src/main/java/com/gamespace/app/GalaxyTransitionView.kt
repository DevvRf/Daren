package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Lightweight four-second black-hole approach for the Library → Swipe to Deploy handoff.
 * A procedural shader replaces the old 92-step ray-march, avoiding video decoding and
 * keeping the render loop suitable for a 60 FPS target on lower-midrange Android GPUs.
 */
class GalaxyTransitionView(context: Context, @Suppress("UNUSED_PARAMETER") gameName: String = "") :
    GLSurfaceView(context), GLSurfaceView.Renderer {

    companion object {
        const val TRANSITION_DURATION_MS = 4_000L
        private const val FRAME_INTERVAL_MS = 16L
        private const val SURFACE_SCALE = 0.80f
        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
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
                val completion = onFinished
                onFinished = null
                // Let SurfaceFlinger present the final black frame before the destination opens.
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
        // Keep the SurfaceView below normal Android views so the upper-right brand text stays visible.
        setZOrderOnTop(false)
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
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 1 && h > 1) {
            val renderWidth = (w * SURFACE_SCALE).toInt().coerceAtLeast(1)
            val renderHeight = (h * SURFACE_SCALE).toInt().coerceAtLeast(1)
            post {
                try {
                    holder.setFixedSize(renderWidth, renderHeight)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        holder.surface.setFrameRate(60f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
                    }
                } catch (_: RuntimeException) {
                }
            }
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        val fragmentSource = try {
            context.resources.openRawResource(R.raw.blackhole_transition).bufferedReader().use { it.readText() }
        } catch (error: Exception) {
            Log.e("GSBlackHoleWrap", "Unable to read black-hole shader", error)
            return
        }
        glProgram = compileProgram(VERTEX_SHADER, fragmentSource)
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

    private fun compileProgram(vertexSource: String, fragmentSource: String): Int {
        fun compile(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            if (shader == 0) return 0
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                Log.e("GSBlackHoleWrap", GLES20.glGetShaderInfoLog(shader))
                GLES20.glDeleteShader(shader)
                return 0
            }
            return shader
        }
        val vertex = compile(GLES20.GL_VERTEX_SHADER, vertexSource)
        if (vertex == 0) return 0
        val fragment = compile(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        if (fragment == 0) {
            GLES20.glDeleteShader(vertex)
            return 0
        }
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        if (status[0] == 0) {
            Log.e("GSBlackHoleWrap", "Shader link failed: " + GLES20.glGetProgramInfoLog(program))
            GLES20.glDeleteProgram(program)
            return 0
        }
        return program
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
