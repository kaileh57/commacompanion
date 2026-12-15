package app.comma.stage

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import app.comma.core.Body
import com.google.android.filament.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*

internal data class StageFrame(
    val body: Body,
    val canvas: Int, val mesh: Int, val accent: Int,
    val yaw: Float = -38f, val pitch: Float = 12f, val wave: Float = -4f, val scan: Float = -1f,
) {
    val cameraScale get() = when (body) {
        Body.Truck -> 1.21
        Body.Van -> 1.06
        Body.Hatchback -> .975
        else -> 1.0
    }
}

/** An event-driven TextureView so the whole stage can be transformed by Compose during flight. */
internal class StageView @JvmOverloads constructor(context: Context, private var firstFrame: (() -> Unit)? = null) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private val worker = HandlerThread("Vehicle stage").apply { start() }
    private val queue = Handler(worker.looper)
    private var renderer: StageRenderer? = null
    private val pending = AtomicBoolean()
    @Volatile private var frame: StageFrame? = null
    private var closed = false

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun present(next: StageFrame) {
        if (frame == next) return
        frame = next
        drawLatest()
    }

    private fun drawLatest() {
        if (!pending.compareAndSet(false, true)) return
        queue.post {
            pending.set(false)
            val state = frame ?: return@post
            if (renderer?.render(state) == false) queue.postDelayed(::drawLatest, 8)
        }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (closed) return
        queue.post { renderer = StageRenderer(context.applicationContext, Surface(texture), width, height) }
        drawLatest()
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) {
        queue.post { renderer?.resize(w, h) }
        drawLatest()
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        firstFrame?.invoke()
        firstFrame = null
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        if (closed) return true
        queue.post { renderer?.close(); renderer = null; texture.release() }
        return false
    }

    fun release() {
        closed = true
        queue.post { renderer?.close(); renderer = null; worker.quitSafely() }
    }
}

private class StageRenderer(context: Context, private val surface: Surface, w: Int, h: Int) {
    init { Filament.init() }
    private val backend = if (context.packageManager.hasSystemFeature(
        android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, (1 shl 22) or (1 shl 12)
    )) Engine.Backend.VULKAN else Engine.Backend.OPENGL
    private val engine = Engine.create(backend)
    private val renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val view = engine.createView()
    private val cameraId = EntityManager.get().create()
    private val camera = engine.createCamera(cameraId)
    private val swap = engine.createSwapChain(surface, SwapChainFlags.CONFIG_TRANSPARENT)
    private val model = StageModel(engine, scene, context.assets)
    private var width = w
    private var aspect = 1.0

    init {
        view.scene = scene
        view.camera = camera
        view.blendMode = View.BlendMode.TRANSLUCENT
        view.isPostProcessingEnabled = false
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply {
            enabled = true
            sampleCount = 4
        }
        renderer.clearOptions = Renderer.ClearOptions().apply {
            clear = true
            clearColor = floatArrayOf(0f, 0f, 0f, 0f)
        }
        resize(w, h)
    }

    fun resize(w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        aspect = width.toDouble() / h.coerceAtLeast(1)
        view.viewport = Viewport(0, 0, width, h)
    }

    fun render(frame: StageFrame): Boolean {
        model.update(frame, width)
        val yaw = Math.toRadians(frame.yaw.toDouble())
        val pitch = Math.toRadians(frame.pitch.toDouble())
        val scale = frame.cameraScale
        val distance = 8.3 * scale
        // A broadside view needs more room. Counter the near end's perspective shift
        // on both halves of an orbit without decentering the nose or tail head-on.
        val side = max(0.0, 1.0 - sin(yaw).pow(2) * 2.95)
        val vertical = 1.34 + max(0.0, sin(pitch) - .22) * 1.76
        val half = max(2.48 + .19 * side * side, vertical * aspect) * scale
        val cx = .31 * sin(yaw) * cos(pitch) * scale
        val cy = when (frame.body) {
            Body.Van -> .80
            Body.Suv -> .72
            Body.Truck -> .78
            else -> .63
        }
        camera.setProjection(2 * Math.toDegrees(atan(half / distance)), aspect, .05, 30.0, Camera.Fov.HORIZONTAL)
        camera.lookAt(cx + sin(yaw) * distance * cos(pitch), cy + distance * sin(pitch),
            cos(yaw) * distance * cos(pitch), cx, cy, 0.0, 0.0, 1.0, 0.0)
        if (!renderer.beginFrame(swap, System.nanoTime())) return false
        renderer.render(view)
        renderer.endFrame()
        return true
    }

    fun close() {
        engine.destroySwapChain(swap)
        model.close()
        engine.destroyRenderer(renderer)
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyCameraComponent(cameraId)
        EntityManager.get().destroy(cameraId)
        engine.flushAndWait()
        engine.destroy()
        surface.release()
    }
}
