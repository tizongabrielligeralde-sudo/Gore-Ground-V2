package com.vrsandbox.app

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates pure OpenGL ES 2.0 polygon (triangle) geometry for:
 * 1) A multi-part humanoid NPC body (head, torso, arms, legs).
 * 2) A tracked polygon hand (palm + 5 articulated digits).
 */
object PolygonAnatomyMesh {

    data class PartSpec(
        val name: String,
        val cx: Float,
        val cy: Float,
        val cz: Float,
        val sx: Float,
        val sy: Float,
        val sz: Float,
        val r: Float,
        val g: Float,
        val b: Float
    )

    data class MeshBuffers(
        val vertexBuffer: FloatBuffer,
        val colorBuffer: FloatBuffer,
        val vertexCount: Int
    )

    fun humanoidParts(
        x: Float = 0f,
        y: Float = 0f,
        z: Float = -3.5f,
        walkPhase: Float = 0f,
        isDown: Boolean = false
    ): List<PartSpec> {
        val swing = if (isDown) 0f else sin(walkPhase) * 0.35f
        val bob = if (isDown) -0.55f else kotlin.math.abs(cos(walkPhase)) * 0.05f

        return listOf(
            // Head
            PartSpec("head", x, y + 1.58f + bob, z, 0.28f, 0.30f, 0.28f, 0.88f, 0.68f, 0.55f),
            // Torso
            PartSpec("torso", x, y + 1.05f + bob, z, 0.56f, 0.68f, 0.30f, 0.26f, 0.34f, 0.52f),
            // Left Arm
            PartSpec(
                "left_arm",
                x - 0.40f,
                y + 1.02f + bob,
                z + swing * 0.45f,
                0.16f,
                0.58f,
                0.16f,
                0.82f,
                0.60f,
                0.48f
            ),
            // Right Arm
            PartSpec(
                "right_arm",
                x + 0.40f,
                y + 1.02f + bob,
                z - swing * 0.45f,
                0.16f,
                0.58f,
                0.16f,
                0.82f,
                0.60f,
                0.48f
            ),
            // Left Leg
            PartSpec(
                "left_leg",
                x - 0.16f,
                y + 0.38f + bob,
                z - swing * 0.55f,
                0.19f,
                0.76f,
                0.20f,
                0.20f,
                0.22f,
                0.28f
            ),
            // Right Leg
            PartSpec(
                "right_leg",
                x + 0.16f,
                y + 0.38f + bob,
                z + swing * 0.55f,
                0.19f,
                0.76f,
                0.20f,
                0.20f,
                0.22f,
                0.28f
            )
        )
    }

    fun handParts(
        x: Float = 0f,
        y: Float = -0.25f,
        z: Float = -1.2f,
        openAmount: Float = 0.7f
    ): List<PartSpec> {
        val spread = (0.03f + openAmount * 0.035f).coerceIn(0.02f, 0.08f)
        val fingerLen = 0.11f + openAmount * 0.04f

        return listOf(
            // Palm
            PartSpec("palm", x, y, z, 0.14f, 0.15f, 0.05f, 0.45f, 0.92f, 0.68f),
            // Thumb
            PartSpec("thumb", x - 0.095f, y - 0.01f, z + 0.02f, 0.045f, 0.09f, 0.045f, 0.65f, 1.0f, 0.80f),
            // Index
            PartSpec("index", x - spread * 1.5f, y + 0.12f, z, 0.035f, fingerLen, 0.035f, 0.65f, 1.0f, 0.80f),
            // Middle
            PartSpec("middle", x - spread * 0.5f, y + 0.13f, z, 0.036f, fingerLen * 1.08f, 0.036f, 0.65f, 1.0f, 0.80f),
            // Ring
            PartSpec("ring", x + spread * 0.5f, y + 0.12f, z, 0.035f, fingerLen, 0.035f, 0.65f, 1.0f, 0.80f),
            // Pinky
            PartSpec("pinky", x + spread * 1.5f, y + 0.10f, z, 0.032f, fingerLen * 0.82f, 0.032f, 0.65f, 1.0f, 0.80f)
        )
    }

    fun buildBuffers(parts: List<PartSpec>): MeshBuffers {
        val positions = ArrayList<Float>(parts.size * 36 * 3)
        val colors = ArrayList<Float>(parts.size * 36 * 4)

        for (p in parts) {
            appendBox(
                positions,
                colors,
                p.cx, p.cy, p.cz,
                p.sx, p.sy, p.sz,
                p.r, p.g, p.b, 1f
            )
        }

        val posArray = positions.toFloatArray()
        val colArray = colors.toFloatArray()

        val vBuf = ByteBuffer.allocateDirect(posArray.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(posArray)
        vBuf.position(0)

        val cBuf = ByteBuffer.allocateDirect(colArray.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(colArray)
        cBuf.position(0)

        return MeshBuffers(
            vertexBuffer = vBuf,
            colorBuffer = cBuf,
            vertexCount = posArray.size / 3
        )
    }

    private fun appendBox(
        posOut: ArrayList<Float>,
        colOut: ArrayList<Float>,
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        val hx = sx * 0.5f
        val hy = sy * 0.5f
        val hz = sz * 0.5f

        val v000 = floatArrayOf(cx - hx, cy - hy, cz - hz)
        val v100 = floatArrayOf(cx + hx, cy - hy, cz - hz)
        val v110 = floatArrayOf(cx + hx, cy + hy, cz - hz)
        val v010 = floatArrayOf(cx - hx, cy + hy, cz - hz)
        val v001 = floatArrayOf(cx - hx, cy - hy, cz + hz)
        val v101 = floatArrayOf(cx + hx, cy - hy, cz + hz)
        val v111 = floatArrayOf(cx + hx, cy + hy, cz + hz)
        val v011 = floatArrayOf(cx - hx, cy + hy, cz + hz)

        // 6 faces * 2 triangles * 3 vertices = 36 vertices
        val faces = arrayOf(
            arrayOf(v001, v101, v111, v001, v111, v011), // front (+Z)
            arrayOf(v100, v000, v010, v100, v010, v110), // back (-Z)
            arrayOf(v000, v001, v011, v000, v011, v010), // left (-X)
            arrayOf(v101, v100, v110, v101, v110, v111), // right (+X)
            arrayOf(v011, v111, v110, v011, v110, v010), // top (+Y)
            arrayOf(v000, v100, v101, v000, v101, v001)  // bottom (-Y)
        )

        val shades = floatArrayOf(1.00f, 0.72f, 0.85f, 0.85f, 1.08f, 0.62f)

        for (f in faces.indices) {
            val shade = shades[f]
            val fr = (r * shade).coerceIn(0f, 1f)
            val fg = (g * shade).coerceIn(0f, 1f)
            val fb = (b * shade).coerceIn(0f, 1f)
            for (pt in faces[f]) {
                posOut.add(pt[0])
                posOut.add(pt[1])
                posOut.add(pt[2])
                colOut.add(fr)
                colOut.add(fg)
                colOut.add(fb)
                colOut.add(a)
            }
        }
    }
}
