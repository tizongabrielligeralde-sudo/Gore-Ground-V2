package com.vrsandbox.app

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class VRRenderer(
    private val sandbox: PhysicsSandboxEngine
) : GLSurfaceView.Renderer {

    @Volatile
    var isStartupActive: Boolean = true

    @Volatile
    var yawDeg: Float = 0f

    @Volatile
    var pitchDeg: Float = 0f

    @Volatile
    var rollDeg: Float = 0f

    private var surfaceWidth: Int = 1
    private var surfaceHeight: Int = 1
    private var lastFrameMs: Long = 0L

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.05f, 0.07f, 0.11f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        lastFrameMs = SystemClock.uptimeMillis()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)

        val aspect = surfaceWidth.toFloat() / surfaceHeight.toFloat()
        Matrix.perspectiveM(projMatrix, 0, 75f, aspect, 0.1f, 100f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowMs = SystemClock.uptimeMillis()
        val dt = ((nowMs - lastFrameMs) / 1000f).coerceIn(0f, 0.1f)
        lastFrameMs = nowMs

        if (!isStartupActive) {
            sandbox.step(dt)
        }

        val clearR = when (sandbox.goreLevel) {
            PhysicsSandboxEngine.GoreLevel.LOW -> 0.05f
            PhysicsSandboxEngine.GoreLevel.MEDIUM -> 0.08f
            PhysicsSandboxEngine.GoreLevel.HIGH -> 0.12f
        }
        GLES20.glClearColor(clearR, 0.06f, 0.09f, 1.0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        Matrix.setIdentityM(viewMatrix, 0)
        Matrix.rotateM(viewMatrix, 0, -rollDeg, 0f, 0f, 1f)
        Matrix.rotateM(viewMatrix, 0, -pitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(viewMatrix, 0, -yawDeg, 0f, 1f, 0f)
        Matrix.translateM(viewMatrix, 0, -sandbox.joystickX * 0.25f, -1.6f, -sandbox.joystickY * 0.25f)

        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
    }
}
