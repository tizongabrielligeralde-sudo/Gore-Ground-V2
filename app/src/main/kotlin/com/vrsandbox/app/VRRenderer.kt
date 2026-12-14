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

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class VRRenderer(private val sandbox: PhysicsSandboxEngine) : GLSurfaceView.Renderer {

    @Volatile var yawDeg: Float = 0f
    @Volatile var pitchDeg: Float = 0f
    @Volatile var rollDeg: Float = 0f
    @Volatile var isStartupActive: Boolean = true

    private var viewportWidth: Int = 1
    private var viewportHeight: Int = 1
    private var lastFrameNs: Long = System.nanoTime()

    private var programId: Int = 0
    private var positionHandle: Int = 0
    private var mvpMatrixHandle: Int = 0
    private var colorHandle: Int = 0

    private lateinit var cubeBuffer: FloatBuffer
    private var cubeVertexCount: Int = 0

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private val vertexShaderCode = """
        uniform mat4 uMVPMatrix;
        attribute vec4 vPosition;
        void main() {
            gl_Position = uMVPMatrix * vPosition;
        }
    """.trimIndent()

    private val fragmentShaderCode = """
        precision mediump float;
        uniform vec4 vColor;
        void main() {
            gl_FragColor = vColor;
        }
    """.trimIndent()

    // Unit cube centered at origin (-0.5..+0.5) with 36 vertices (12 triangles)
    private val cubeVertices = floatArrayOf(
        // Front (+Z)
        -0.5f, -0.5f,  0.5f,   0.5f, -0.5f,  0.5f,   0.5f,  0.5f,  0.5f,
        -0.5f, -0.5f,  0.5f,   0.5f,  0.5f,  0.5f,  -0.5f,  0.5f,  0.5f,
        // Back (-Z)
         0.5f, -0.5f, -0.5f,  -0.5f, -0.5f, -0.5f,  -0.5f,  0.5f, -0.5f,
         0.5f, -0.5f, -0.5f,  -0.5f,  0.5f, -0.5f,   0.5f,  0.5f, -0.5f,
        // Left (-X)
        -0.5f, -0.5f, -0.5f,  -0.5f, -0.5f,  0.5f,  -0.5f,  0.5f,  0.5f,
        -0.5f, -0.5f, -0.5f,  -0.5f,  0.5f,  0.5f,  -0.5f,  0.5f, -0.5f,
        // Right (+X)
         0.5f, -0.5f,  0.5f,   0.5f, -0.5f, -0.5f,   0.5f,  0.5f, -0.5f,
         0.5f, -0.5f,  0.5f,   0.5f,  0.5f, -0.5f,   0.5f,  0.5f,  0.5f,
        // Top (+Y)
        -0.5f,  0.5f,  0.5f,   0.5f,  0.5f,  0.5f,   0.5f,  0.5f, -0.5f,
        -0.5f,  0.5f,  0.5f,   0.5f,  0.5f, -0.5f,  -0.5f,  0.5f, -0.5f,
        // Bottom (-Y)
        -0.5f, -0.5f, -0.5f,   0.5f, -0.5f, -0.5f,   0.5f, -0.5f,  0.5f,
        -0.5f, -0.5f, -0.5f,   0.5f, -0.5f,  0.5f,  -0.5f, -0.5f,  0.5f
    )

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.06f, 0.07f, 0.10f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)

        cubeBuffer = ByteBuffer.allocateDirect(cubeVertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(cubeVertices)
                position(0)
            }
        cubeVertexCount = cubeVertices.size / 3

        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexShaderCode)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentShaderCode)

        programId = GLES20.glCreateProgram().also { prog ->
            GLES20.glAttachShader(prog, vShader)
            GLES20.glAttachShader(prog, fShader)
            GLES20.glLinkProgram(prog)
        }

        positionHandle = GLES20.glGetAttribLocation(programId, "vPosition")
        mvpMatrixHandle = GLES20.glGetUniformLocation(programId, "uMVPMatrix")
        colorHandle = GLES20.glGetUniformLocation(programId, "vColor")
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = ((now - lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
        lastFrameNs = now

        if (!isStartupActive) {
            sandbox.update(dt, yawDeg)
        }

        GLES20.glUseProgram(programId)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, cubeBuffer)

        val halfWidth = (viewportWidth / 2).coerceAtLeast(1)
        val rightWidth = (viewportWidth - halfWidth).coerceAtLeast(1)

        // Left Eye Viewport
        renderEye(
            x = 0,
            y = 0,
            w = halfWidth,
            h = viewportHeight,
            eyeOffsetX = -sandbox.lensIpdMeters * 0.5f
        )

        // Right Eye Viewport
        renderEye(
            x = halfWidth,
            y = 0,
            w = rightWidth,
            h = viewportHeight,
            eyeOffsetX = sandbox.lensIpdMeters * 0.5f
        )

        GLES20.glDisableVertexAttribArray(positionHandle)
    }

    private fun renderEye(x: Int, y: Int, w: Int, h: Int, eyeOffsetX: Float) {
        GLES20.glViewport(x, y, w, h)
        GLES20.glScissor(x, y, w, h)

        val bgRed = if (sandbox.isDummyDown) 0.18f else 0.06f
        GLES20.glClearColor(bgRed, 0.07f, 0.11f, 1.0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val aspect = w.toFloat() / h.toFloat().coerceAtLeast(1f)
        val fov = sandbox.lensFovDegrees.coerceIn(60f, 115f)
        Matrix.perspectiveM(projMatrix, 0, fov, aspect, 0.05f, 120f)

        // Compute look direction from gyroscope yaw & pitch
        val yawRad = Math.toRadians(yawDeg.toDouble())
        val pitchRad = Math.toRadians(pitchDeg.toDouble())

        val eyeX = sandbox.playerX + eyeOffsetX
        val eyeY = sandbox.playerY + 1.65f
        val eyeZ = sandbox.playerZ

        val dirX = (-sin(yawRad) * cos(pitchRad)).toFloat()
        val dirY = sin(pitchRad).toFloat()
        val dirZ = (-cos(yawRad) * cos(pitchRad)).toFloat()

        Matrix.setLookAtM(
            viewMatrix, 0,
            eyeX, eyeY, eyeZ,
            eyeX + dirX, eyeY + dirY, eyeZ + dirZ,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // 1. Arena Floor Mesh
        drawCube(
            x = 0f, y = -0.1f, z = 0f,
            sx = 28f, sy = 0.2f, sz = 28f,
            rotX = 0f, rotY = 0f, rotZ = 0f,
            rgba = floatArrayOf(0.16f, 0.18f, 0.22f, 1.0f)
        )

        // Floor reference grid strips
        for (i in -6..6) {
            val pos = i * 2.0f
            drawCube(
                x = pos, y = 0.005f, z = 0f,
                sx = 0.04f, sy = 0.01f, sz = 24f,
                rotX = 0f, rotY = 0f, rotZ = 0f,
                rgba = floatArrayOf(0.26f, 0.30f, 0.38f, 1.0f)
            )
            drawCube(
                x = 0f, y = 0.005f, z = pos,
                sx = 24f, sy = 0.01f, sz = 0.04f,
                rotX = 0f, rotY = 0f, rotZ = 0f,
                rgba = floatArrayOf(0.26f, 0.30f, 0.38f, 1.0f)
            )
        }

        // 2. NPC Dummy 3D Mesh (Head, Torso, Arms, Ragdoll / Limb Detachment State)
        val dx = sandbox.dummyBaseX
        val dy = sandbox.dummyBaseY
        val dz = sandbox.dummyBaseZ
        val fallTilt = if (sandbox.isDummyDown) sandbox.ragdollTiltAngle else 0f
        val torsoY = if (sandbox.isDummyDown) dy + 0.35f else dy + 1.15f
        val headY = if (sandbox.isDummyDown) dy + 0.55f else dy + 1.72f

        val dummyColor = if (sandbox.isDummyDown) {
            floatArrayOf(0.45f, 0.15f, 0.15f, 1.0f)
        } else {
            floatArrayOf(0.82f, 0.68f, 0.55f, 1.0f)
        }

        // Torso
        drawCube(
            x = dx, y = torsoY, z = dz,
            sx = 0.52f, sy = 0.72f, sz = 0.30f,
            rotX = fallTilt, rotY = 0f, rotZ = 0f,
            rgba = dummyColor
        )

        // Head
        drawCube(
            x = dx, y = headY, z = dz + (if (sandbox.isDummyDown) 0.38f else 0f),
            sx = 0.34f, sy = 0.34f, sz = 0.34f,
            rotX = fallTilt, rotY = 0f, rotZ = 0f,
            rgba = floatArrayOf(0.90f, 0.76f, 0.62f, 1.0f)
        )

        // Left Arm (detaches/drifts outward when limb damage threshold is reached)
        val leftArmOffsetX = if (sandbox.isLimbDetached) -0.85f else -0.40f
        val leftArmY = if (sandbox.isLimbDetached) 0.45f else torsoY + 0.05f
        drawCube(
            x = dx + leftArmOffsetX, y = leftArmY, z = dz,
            sx = 0.18f, sy = 0.58f, sz = 0.18f,
            rotX = fallTilt, rotY = 0f, rotZ = if (sandbox.isLimbDetached) 35f else 8f,
            rgba = if (sandbox.isLimbDetached) floatArrayOf(0.68f, 0.08f, 0.08f, 1.0f) else dummyColor
        )

        // Right Arm
        drawCube(
            x = dx + 0.40f, y = torsoY + 0.05f, z = dz,
            sx = 0.18f, sy = 0.58f, sz = 0.18f,
            rotX = fallTilt, rotY = 0f, rotZ = -8f,
            rgba = dummyColor
        )

        // 3. Spawned 3D Weapons
        for (weapon in sandbox.spawnedWeapons) {
            val weaponColor = when (weapon.type) {
                PhysicsSandboxEngine.WeaponType.BLADE -> floatArrayOf(0.75f, 0.82f, 0.90f, 1.0f)
                PhysicsSandboxEngine.WeaponType.BAT -> floatArrayOf(0.62f, 0.40f, 0.22f, 1.0f)
                PhysicsSandboxEngine.WeaponType.KNIFE -> floatArrayOf(0.88f, 0.28f, 0.28f, 1.0f)
            }
            drawCube(
                x = weapon.x,
                y = weapon.y,
                z = weapon.z,
                sx = 0.12f,
                sy = 0.12f,
                sz = 0.85f,
                rotX = weapon.swingProgress * -55f,
                rotY = yawDeg,
                rotZ = 0f,
                rgba = weaponColor
            )
        }

        // 4. Gore / Blood Burst Cubes
        for (particle in sandbox.goreParticles) {
            val scale = (0.14f * (particle.life / particle.maxLife.coerceAtLeast(0.01f))).coerceAtLeast(0.03f)
            drawCube(
                x = particle.x,
                y = particle.y,
                z = particle.z,
                sx = scale,
                sy = scale,
                sz = scale,
                rotX = 0f,
                rotY = 0f,
                rotZ = 0f,
                rgba = floatArrayOf(0.76f, 0.04f, 0.06f, 1.0f)
            )
        }
    }

    private fun drawCube(
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, sz: Float,
        rotX: Float, rotY: Float, rotZ: Float,
        rgba: FloatArray
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        if (rotY != 0f) Matrix.rotateM(modelMatrix, 0, rotY, 0f, 1f, 0f)
        if (rotX != 0f) Matrix.rotateM(modelMatrix, 0, rotX, 1f, 0f, 0f)
        if (rotZ != 0f) Matrix.rotateM(modelMatrix, 0, rotZ, 0f, 0f, 1f)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)

        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpMatrixHandle, 1, false, mvpMatrix, 0)
        GLES20.glUniform4fv(colorHandle, 1, rgba, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, cubeVertexCount)
    }

    private fun compileShader(type: Int, shaderCode: String): Int {
        return GLES20.glCreateShader(type).also { shader ->
            GLES20.glShaderSource(shader, shaderCode)
            GLES20.glCompileShader(shader)
        }
    }
}
