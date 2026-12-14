package com.vrsandbox.app

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Generates multi-block OpenGL ES 2.0 polygon meshes (3 blocks per weapon)
 * so guns and melee weapons read clearly in 3D space.
 */
object WeaponPolygonMesh {

    fun weaponParts(
        weaponName: String,
        x: Float = 0.25f,
        y: Float = -0.22f,
        z: Float = -0.95f
    ): List<PolygonAnatomyMesh.PartSpec> {
        val upper = weaponName.uppercase()
        return when {
            upper.contains("GUN") || upper.contains("PISTOL") || upper.contains("RIFLE") || upper.contains("SHOTGUN") -> {
                listOf(
                    // Block 1: Receiver / Body
                    PolygonAnatomyMesh.PartSpec(
                        "gun_body", x, y + 0.03f, z,
                        0.06f, 0.08f, 0.22f, 0.22f, 0.24f, 0.28f
                    ),
                    // Block 2: Barrel
                    PolygonAnatomyMesh.PartSpec(
                        "gun_barrel", x, y + 0.05f, z - 0.17f,
                        0.035f, 0.035f, 0.16f, 0.14f, 0.15f, 0.18f
                    ),
                    // Block 3: Grip / Magazine
                    PolygonAnatomyMesh.PartSpec(
                        "gun_grip", x, y - 0.045f, z + 0.04f,
                        0.045f, 0.11f, 0.065f, 0.36f, 0.24f, 0.16f
                    )
                )
            }
            else -> {
                // Melee / Blade / Club 3-block build
                listOf(
                    // Block 1: Hilt / Grip
                    PolygonAnatomyMesh.PartSpec(
                        "melee_grip", x, y - 0.06f, z,
                        0.04f, 0.12f, 0.04f, 0.34f, 0.22f, 0.14f
                    ),
                    // Block 2: Crossguard / Collars
                    PolygonAnatomyMesh.PartSpec(
                        "melee_guard", x, y + 0.01f, z,
                        0.12f, 0.03f, 0.05f, 0.55f, 0.58f, 0.64f
                    ),
                    // Block 3: Blade / Strike Head
                    PolygonAnatomyMesh.PartSpec(
                        "melee_blade", x, y + 0.16f, z,
                        0.055f, 0.28f, 0.02f, 0.78f, 0.82f, 0.88f
                    )
                )
            }
        }
    }

    fun buildBuffers(parts: List<PolygonAnatomyMesh.PartSpec>): PolygonAnatomyMesh.MeshBuffers {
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

        return PolygonAnatomyMesh.MeshBuffers(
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

        val faces = arrayOf(
            arrayOf(v001, v101, v111, v001, v111, v011),
            arrayOf(v100, v000, v010, v100, v010, v110),
            arrayOf(v000, v001, v011, v000, v011, v010),
            arrayOf(v101, v100, v110, v101, v110, v111),
            arrayOf(v011, v111, v110, v011, v110, v010),
            arrayOf(v000, v100, v101, v000, v101, v001)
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
