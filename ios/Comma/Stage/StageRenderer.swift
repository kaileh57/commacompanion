import MetalKit

/// Draws the vehicle in three passes: a dark shell, a faint see-through wire, and the contour wire on top.
final class StageRenderer: NSObject, MTKViewDelegate {
    private struct Uniforms {
        var viewProjection: simd_float4x4
        var eye: SIMD4<Float>
        var ink: SIMD4<Float>
        var accent: SIMD4<Float>
        var canvas: SIMD4<Float>
        var opacity: Float
        var thickness: Float
        var wave: Float
        var scan: Float
    }

    private struct Buffers { let shell, shellIndices, wire, wireIndices: MTLBuffer }

    static let samples = 4
    private let device: MTLDevice
    private let queue: MTLCommandQueue
    private let shell: MTLRenderPipelineState
    private let wire: MTLRenderPipelineState
    private let solid: MTLDepthStencilState
    private let over: MTLDepthStencilState
    private let through: MTLDepthStencilState
    private var meshes: [Body: Buffers] = [:]
    var frame: StageFrame?

    init?(view: MTKView) {
        guard let device = MTLCreateSystemDefaultDevice(), let queue = device.makeCommandQueue(),
              let url = Bundle.main.url(forResource: "Stage", withExtension: "shader"),
              let source = try? String(contentsOf: url, encoding: .utf8) else { return nil }
        let library: MTLLibrary
        do { library = try device.makeLibrary(source: source, options: nil) } catch {
            NSLog("Stage shader: %@", String(describing: error))
            return nil
        }
        self.device = device
        self.queue = queue
        view.device = device
        view.colorPixelFormat = .bgra8Unorm_srgb
        view.depthStencilPixelFormat = .depth32Float
        view.sampleCount = Self.samples
        view.clearColor = MTLClearColor(red: 0, green: 0, blue: 0, alpha: 0)

        let layout = MTLVertexDescriptor()
        for (i, (format, offset)) in [(MTLVertexFormat.float3, 0), (.float3, 12), (.float, 24)].enumerated() {
            layout.attributes[i].format = format
            layout.attributes[i].offset = offset
            layout.attributes[i].bufferIndex = 0
        }
        layout.layouts[0].stride = VehicleMesh.stride

        func pipeline(_ name: String, blended: Bool) -> MTLRenderPipelineState? {
            let descriptor = MTLRenderPipelineDescriptor()
            descriptor.vertexFunction = library.makeFunction(name: name + "_vertex")
            descriptor.fragmentFunction = library.makeFunction(name: name + "_fragment")
            descriptor.vertexDescriptor = layout
            descriptor.rasterSampleCount = Self.samples
            descriptor.depthAttachmentPixelFormat = .depth32Float
            let color = descriptor.colorAttachments[0]!
            color.pixelFormat = .bgra8Unorm_srgb
            color.isBlendingEnabled = blended
            // The wire's color is already multiplied by its coverage.
            color.sourceRGBBlendFactor = .one
            color.sourceAlphaBlendFactor = .one
            color.destinationRGBBlendFactor = .oneMinusSourceAlpha
            color.destinationAlphaBlendFactor = .oneMinusSourceAlpha
            return try? device.makeRenderPipelineState(descriptor: descriptor)
        }
        func depth(_ compare: MTLCompareFunction, writes: Bool) -> MTLDepthStencilState? {
            let descriptor = MTLDepthStencilDescriptor()
            descriptor.depthCompareFunction = compare
            descriptor.isDepthWriteEnabled = writes
            return device.makeDepthStencilState(descriptor: descriptor)
        }
        guard let shell = pipeline("shell", blended: false), let wire = pipeline("wire", blended: true),
              let solid = depth(.less, writes: true), let over = depth(.lessEqual, writes: false),
              let through = depth(.always, writes: false) else { return nil }
        (self.shell, self.wire, self.solid, self.over, self.through) = (shell, wire, solid, over, through)
    }

    private func buffers(_ body: Body) -> Buffers? {
        if let known = meshes[body] { return known }
        guard let mesh = VehicleMesh.load(body) else { return nil }
        func buffer(_ data: Data) -> MTLBuffer? {
            data.withUnsafeBytes { device.makeBuffer(bytes: $0.baseAddress!, length: data.count) }
        }
        guard let a = buffer(mesh.shell), let b = buffer(mesh.shellIndices), let c = buffer(mesh.wire),
              let d = buffer(mesh.wireIndices) else { return nil }
        meshes[body] = Buffers(shell: a, shellIndices: b, wire: c, wireIndices: d)
        return meshes[body]
    }

    func mtkView(_ view: MTKView, drawableSizeWillChange size: CGSize) {}

    func draw(in view: MTKView) {
        let size = view.drawableSize
        guard let frame, size.width > 0, size.height > 0, let mesh = buffers(frame.body),
              let pass = view.currentRenderPassDescriptor, let drawable = view.currentDrawable,
              let commands = queue.makeCommandBuffer(),
              let encoder = commands.makeRenderCommandEncoder(descriptor: pass) else { return }
        let camera = frame.camera(aspect: size.width / size.height)
        // Cancel the camera framing scale so the wire has one projected width across the fleet.
        let thickness = Float((6.9 * frame.cameraScale / size.width).clamped(0.0042, 0.012))
        var uniforms = Uniforms(viewProjection: camera.matrix, eye: SIMD4(camera.eye, 1), ink: frame.mesh,
                                accent: frame.accent, canvas: frame.canvas, opacity: 1, thickness: thickness,
                                wave: Float(frame.wave), scan: Float(frame.scan))
        func draw(_ pipeline: MTLRenderPipelineState, _ depth: MTLDepthStencilState, _ vertices: MTLBuffer,
                  _ indices: MTLBuffer, opacity: Float) {
            uniforms.opacity = opacity
            encoder.setRenderPipelineState(pipeline)
            encoder.setDepthStencilState(depth)
            encoder.setVertexBuffer(vertices, offset: 0, index: 0)
            encoder.setVertexBytes(&uniforms, length: MemoryLayout<Uniforms>.stride, index: 1)
            encoder.setFragmentBytes(&uniforms, length: MemoryLayout<Uniforms>.stride, index: 1)
            encoder.drawIndexedPrimitives(type: .triangle, indexCount: indices.length / 4, indexType: .uint32,
                                          indexBuffer: indices, indexBufferOffset: 0)
        }
        encoder.setCullMode(.none)
        draw(shell, solid, mesh.shell, mesh.shellIndices, opacity: 1)
        draw(wire, through, mesh.wire, mesh.wireIndices, opacity: 0.024)
        draw(wire, over, mesh.wire, mesh.wireIndices, opacity: 0.93)
        encoder.endEncoding()
        commands.present(drawable)
        commands.commit()
    }
}
