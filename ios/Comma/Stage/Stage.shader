#include <metal_stdlib>
using namespace metal;

// The vehicle's two passes: a dark shell with faint section lines, and camera-facing contour ribbons.

struct Uniforms {
    float4x4 viewProjection;
    float4 eye;
    float4 ink;
    float4 accent;
    float4 canvas;
    float opacity;
    float thickness;
    float wave;
    float scan;
};

struct VertexIn {
    float3 position [[attribute(0)]];
    // The surface normal on the shell; the line's direction on a ribbon.
    float3 normal [[attribute(1)]];
    // The paint finish on the shell; the signed stroke weight on a ribbon.
    float extra [[attribute(2)]];
};

struct ShellOut {
    float4 position [[position]];
    float3 normal;
    float3 local;
    float finish;
};

struct WireOut {
    float4 position [[position]];
    float4 stroke;
};

static float3 toLinear(float3 c) {
    return mix(c / 12.92, pow((c + 0.055) / 1.055, float3(2.4)), step(float3(0.04045), c));
}

vertex ShellOut shell_vertex(VertexIn in [[stage_in]], constant Uniforms& uniforms [[buffer(1)]]) {
    ShellOut out;
    out.position = uniforms.viewProjection * float4(in.position, 1.0);
    out.normal = in.normal;
    out.local = in.position;
    out.finish = in.extra;
    return out;
}

// Anti-aliased body-section lines. Sub-pixel intervals fade out during the drop.
static float section(float value) {
    float width = max(0.0001, fwidth(value));
    float dist = abs(fract(value + 0.5) - 0.5) / width;
    return (1.0 - smoothstep(0.0, 1.0, dist)) * (1.0 - smoothstep(0.13, 0.34, width));
}

fragment float4 shell_fragment(ShellOut in [[stage_in]], constant Uniforms& uniforms [[buffer(1)]]) {
    float3 n = normalize(in.normal);
    float3 view = normalize(uniforms.eye.xyz - in.local);
    float finish = in.finish;
    float edge = 1.0 - min(1.0, abs(dot(n, view)));
    float rim = 0.19 * pow(edge, 3.0) + 0.56 * pow(edge, 11.0);
    float upper = max(0.0, n.y);
    float streak = 1.0 - smoothstep(0.0, 0.17, abs(reflect(-view, n).y - 0.54));
    float shoulder = smoothstep(0.46, 0.89, upper);
    float ink = (0.035 + 0.065 * upper + 0.037 * shoulder + 0.092 * streak) * finish + rim * (0.39 + finish * 0.61);
    float3 p = in.local;
    float side = smoothstep(0.35, 0.88, abs(n.z));
    float ribs = section((p.x + 0.09 * p.y * p.y + 0.048 * p.z * p.z) * 4.4);
    float bands = section((p.y - p.x * 0.056 + 0.05 * abs(p.z)) * 7.0);
    float seams = section(p.z * 5.5);
    float runs = mix(seams, bands, side);
    float envelope = (1.0 - smoothstep(0.93, 1.0, edge)) * smoothstep(0.44, 0.86, finish);
    ink += max(ribs, runs) * 0.125 * envelope;
    return float4(toLinear(mix(uniforms.canvas.rgb, uniforms.ink.rgb, saturate(ink))), 1.0);
}

vertex WireOut wire_vertex(VertexIn in [[stage_in]], constant Uniforms& uniforms [[buffer(1)]]) {
    float3 eye = normalize(uniforms.eye.xyz - in.position);
    float3 offset = normalize(cross(eye, in.normal));
    float weight = in.extra;
    float strength = abs(weight);
    float width = uniforms.thickness * (0.56 + strength * 0.67);
    float3 world = in.position + offset * width * sign(weight) + eye * 0.006;
    WireOut out;
    out.position = uniforms.viewProjection * float4(world, 1.0);
    out.stroke = float4(sign(weight), strength, in.position.x, in.position.y);
    return out;
}

fragment float4 wire_fragment(WireOut in [[stage_in]], constant Uniforms& uniforms [[buffer(1)]]) {
    float4 line = in.stroke;
    float a = (1.0 - smoothstep(0.22, 1.0, abs(line.x))) * min(1.0, line.y) * uniforms.opacity;
    float wave = 1.0 - smoothstep(0.0, 0.49, abs(uniforms.wave - line.z));
    float scan = 1.0 - smoothstep(0.0, 0.24, abs(uniforms.scan - line.w));
    float highlight = max(wave, scan);
    float3 color = toLinear(mix(uniforms.ink.rgb, uniforms.accent.rgb, highlight));
    a = min(1.0, a * (1.0 + highlight));
    return float4(color * a, a);
}
