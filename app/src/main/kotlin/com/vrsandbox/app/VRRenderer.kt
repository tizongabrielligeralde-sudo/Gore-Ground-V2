package com.vrsandbox.app

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class VRRenderer(private val sandbox: PhysicsSandboxEngine) : GLSurfaceView.Renderer {
    @Volatile var yawDeg: Float = 0f
    @Volatile var pitchDeg: Float = 0f

    private var widthPx: Int = 1
    private var heightPx: Int = 1
    private var lastTimeNs: Long = System.nanoTime()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.08f, 0.08f, 0.11f, 1.0f)
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        widthPx = width.coerceAtLeast(1)
        heightPx = height.coerceAtLeast(1)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = ((now - lastTimeNs) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
        lastTimeNs = now

        sandbox.update(dt)

        val halfW = widthPx / 2
        // Left Eye
        renderEyeViewport(0, 0, halfW, heightPx, isRightEye = false)
        // Right Eye
        renderEyeViewport(halfW, 0, widthPx - halfW, heightPx, isRightEye = true)
    }

    private fun renderEyeViewport(x: Int, y: Int, w: Int, h: Int, isRightEye: Boolean) {
        GLES20.glViewport(x, y, w, h)
        GLES20.glScissor(x, y, w, h)

        val tint = if (sandbox.isDummyDown) 0.25f else 0.10f
        val eyeShift = if (isRightEye) 0.02f else 0.0f
        GLES20.glClearColor(tint + eyeShift, 0.08f, 0.12f, 1.0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GL10.GL_DEPTH_BUFFER_BIT)
    }
}
