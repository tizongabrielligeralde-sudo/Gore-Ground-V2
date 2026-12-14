package com.vrsandbox.app

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Generates a 3-part OpenGL ES 2.0 polygon weapon table placed near spawn.
 */
object WeaponTableMesh {

    fun tableParts(
        x: Float = 0f,
        y: Float = 0f,
        z: Float = -1.85f
    ): List<PolygonAnatomyMesh.PartSpec> {
        return listOf(
            // Tabletop slab
            PolygonAnatomyMesh.PartSpec(
                "table_top", x, y + 0.72f, z,
                1.40f, 0.08f, 0.65f, 0.42f, 0.27f, 0.16f
            ),
            // Left support leg
            PolygonAnatomyMesh.PartSpec(
                "table_leg_left", x - 0.56f, y + 0.34f, z,
                0.08f, 0.68f, 0.50f, 0.28f, 0.18f, 0.12f
            ),
            // Right support leg
            PolygonAnatomyMesh.PartSpec(
                "table_leg_right", x + 0.56f, y + 0.34f, z,
                0.08f, 0.68f, 0.50f, 0.28f, 0.18f, 0.12f
            )
        )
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
