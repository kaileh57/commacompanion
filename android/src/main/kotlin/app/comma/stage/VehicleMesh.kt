package app.comma.stage

import android.content.res.AssetManager
import android.util.LruCache
import app.comma.core.Body
import org.json.JSONObject
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

private fun buffer(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN)

internal class Part(val name: String, val vertices: ByteBuffer, val indices: ByteBuffer) {
    val stride = 28
    val count get() = indices.capacity() / 4
}

/** Only reads our baked, local GLBs. Cache the two sides of a garage switch. */
internal object VehicleMesh {
    private val cache = LruCache<Body, List<Part>>(2)

    @Synchronized
    fun load(assets: AssetManager, body: Body): List<Part> = cache[body] ?: run {
        val bytes = assets.open("stage/$body.glb").use { input ->
            ByteArray(input.available()).also { DataInputStream(input).readFully(it) }
        }
        val glb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(glb.int == 0x46546C67 && glb.int == 2)
        val headerSize = glb.getInt(12)
        val json = JSONObject(String(bytes, 20, headerSize, Charsets.UTF_8))
        val accessors = json.getJSONArray("accessors")
        val views = json.getJSONArray("bufferViews")
        val meshes = json.getJSONArray("meshes")
        fun viewId(id: Int) = accessors.getJSONObject(id).getInt("bufferView")
        fun read(id: Int, upload: Boolean = false): ByteBuffer {
            val view = views.getJSONObject(viewId(id))
            val start = 28 + headerSize + view.getInt("byteOffset")
            val size = view.getInt("byteLength")
            if (upload) return buffer(size).apply { put(bytes, start, size); flip() }
            return ByteBuffer.wrap(bytes, start, size).slice().order(ByteOrder.LITTLE_ENDIAN)
        }
        List(meshes.length()) { index ->
            val mesh = meshes.getJSONObject(index)
            val name = mesh.getString("name")
            val primitive = mesh.getJSONArray("primitives").getJSONObject(0)
            val attrs = primitive.getJSONObject("attributes")
            val positions = attrs.getInt("POSITION")
            val indices = primitive.getInt("indices")
            when (name) {
                "chassis" -> {
                    // Blender already packed all seven floats in Filament's vertex layout.
                    val view = viewId(positions)
                    require(viewId(attrs.getInt("NORMAL")) == view && viewId(attrs.getInt("_FINISH")) == view)
                    Part(name, read(positions, upload = true), read(indices, upload = true))
                }
                "chassis_wire" -> ribbons(name, read(positions), read(indices), read(attrs.getInt("_STROKE")))
                else -> error("Unexpected mesh $name")
            }
        }.also { cache.put(body, it) }
    }

    // Each line becomes a camera-facing ribbon. Its width stays in screen pixels during rotation.
    private fun ribbons(name: String, xyz: ByteBuffer, lines: ByteBuffer, weights: ByteBuffer): Part {
        val count = lines.remaining() / 8
        val vertices = buffer(count * 4 * 28)
        val indices = buffer(count * 6 * 4)
        val v = vertices.asFloatBuffer()
        val idx = indices.asIntBuffer()
        val segment = FloatArray(28)
        repeat(count) { i ->
            val a = lines.int * 12
            val b = lines.int * 12
            val weight = weights.getFloat(a / 3)
            for (axis in 0..2) {
                val from = xyz.getFloat(a + axis * 4)
                val to = xyz.getFloat(b + axis * 4)
                segment[axis] = from
                segment[7 + axis] = from
                segment[14 + axis] = to
                segment[21 + axis] = to
                for (j in 0..3) segment[j * 7 + axis + 3] = to - from
            }
            segment[6] = weight
            segment[13] = -weight
            segment[20] = weight
            segment[27] = -weight
            v.put(segment)
            val start = i * 4
            idx.put(start).put(start + 1).put(start + 2)
            idx.put(start + 2).put(start + 1).put(start + 3)
        }
        return Part(name, vertices, indices)
    }
}
