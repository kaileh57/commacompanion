package app.comma.stage

import android.content.res.AssetManager
import com.google.android.filament.*
import com.google.android.filament.VertexBuffer.AttributeType
import com.google.android.filament.VertexBuffer.VertexAttribute

/** All native allocations here are confined to the render thread. */
internal class StageModel(private val engine: Engine, private val scene: Scene, private val assets: AssetManager) {
    private val materials = mutableMapOf<String, Material>()
    private val instances = mutableMapOf<String, MaterialInstance>()
    private val entities = mutableListOf<Int>()
    private val buffers = mutableListOf<Pair<VertexBuffer, IndexBuffer>>()
    private var last: StageFrame? = null
    private var lastWidth = 0

    fun update(s: StageFrame, width: Int) {
        val previous = last?.takeIf { it.body == s.body }
        if (previous == null) {
            val parts = VehicleMesh.load(assets, s.body)
            reset()
            parts.forEach(::attach)
        }
        // During a flight only the camera moves. Avoid resending unchanged uniforms.
        if (previous != null && lastWidth == width && previous.mesh == s.mesh && previous.canvas == s.canvas &&
            previous.accent == s.accent && previous.wave == s.wave && previous.scan == s.scan) return
        instances.forEach { (name, m) ->
            if (previous?.mesh != s.mesh) m.rgb("ink", s.mesh)
            if (name == "chassis") {
                if (previous?.canvas != s.canvas) m.rgb("canvas", s.canvas)
            } else {
                if (previous?.accent != s.accent) m.rgb("accent", s.accent)
                if (previous == null) m.setParameter("opacity", if (name == "ghost") .024f else .93f)
                if (previous == null || lastWidth != width) {
                    // Cancel the camera framing scale so the wire has one projected width across the fleet.
                    val stroke = 6.9f * s.cameraScale.toFloat()
                    m.setParameter("thickness", (stroke / width).coerceIn(.0042f, .012f))
                }
                if (previous?.wave != s.wave) m.setParameter("wave", s.wave)
                if (previous?.scan != s.scan) m.setParameter("scan", s.scan)
            }
        }
        last = s
        lastWidth = width
    }

    private fun attach(part: Part) {
        val vb = VertexBuffer.Builder().bufferCount(1).vertexCount(part.vertices.capacity() / part.stride)
            .attribute(VertexAttribute.POSITION, 0, AttributeType.FLOAT3, 0, part.stride)
            .attribute(VertexAttribute.CUSTOM0, 0, AttributeType.FLOAT4, 12, part.stride)
            .build(engine)
        vb.setBufferAt(engine, 0, part.vertices.duplicate())
        val ib = IndexBuffer.Builder().indexCount(part.count).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine)
        ib.setBuffer(engine, part.indices.duplicate())
        buffers += vb to ib
        fun render(name: String, shader: String, layer: Int) {
            val material = materials.getOrPut(shader) {
                val bytes = assets.open("stage/$shader.filamat").use { it.readBytes() }
                Material.Builder().payload(java.nio.ByteBuffer.wrap(bytes), bytes.size).build(engine)
            }.createInstance()
            instances[name] = material
            val id = EntityManager.get().create()
            RenderableManager.Builder(1).culling(false).castShadows(false).receiveShadows(false)
                .boundingBox(Box(0f, .8f, 0f, 3f, 1.2f, 1.3f))
                .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib)
                .material(0, material).priority(layer).build(engine, id)
            entities += id
            scene.addEntity(id)
        }
        when (part.name) {
            "chassis" -> render(part.name, "shell", 0)
            "chassis_wire" -> {
                render("ghost", "ghost", 1)
                render(part.name, "contour", 2)
            }
        }
    }

    private fun reset() {
        entities.forEach { scene.removeEntity(it); engine.destroyEntity(it); EntityManager.get().destroy(it) }
        entities.clear()
        instances.values.forEach(engine::destroyMaterialInstance)
        instances.clear()
        buffers.forEach { (v, i) -> engine.destroyVertexBuffer(v); engine.destroyIndexBuffer(i) }
        buffers.clear()
    }

    fun close() {
        reset()
        materials.values.forEach(engine::destroyMaterial)
        materials.clear()
    }
}

private fun MaterialInstance.rgb(key: String, color: Int) {
    setParameter(key, (color shr 16 and 255) / 255f, (color shr 8 and 255) / 255f, (color and 255) / 255f)
}
