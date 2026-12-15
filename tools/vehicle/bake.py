"""Bake a studio GLB with weighted crease edges from a licensed vehicle mesh.

Run through Blender --background --python-exit-code 1 -P tools/vehicle/bake.py -- Prius source.glb
The original bodywork stays in 3D. No projected lines, fixtures, or screen-space decals.
"""
from collections import defaultdict
from math import cos, radians
from pathlib import Path
import sys, bpy
from mathutils import Vector
sys.path.insert(0, str(Path(__file__).resolve().parent))
from geometry import Mesh, save
import prius
from fleet import Fleet

out = Path(__file__).resolve().parents[2] / "android/src/main/assets/stage"
body, filename = sys.argv[-2:]
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=str(Path(filename).resolve()))
objects = [o for o in bpy.context.scene.objects if o.type == 'MESH']

model = prius if body=="Prius" else Fleet(body, objects)

# Map each source's material groups onto a small, shared ink palette.
# Columns are finish intensity, seam opacity, minimum crease angle and crease opacity.
styles = {
    'skin':(.9,0,180,0), 'disc':(.32,.4,40,.38),
    'paint':(1.0, .91, 12, .79), 'glass':(.21, .84, 35, .31),
    'lamp':(.64, 1.0, 19, .72), 'frame':(.51, .67, 25, .53),
    'alloy':(.88, .83, 35, .74), 'tyre':(.31, .74, 24, .57),
    'badge':(1., .85, 30, .47), 'trim':(.38, .37, 37, .31)
}

shell = Mesh('chassis')
wire = Mesh('chassis_wire', True)
lines = {}
def bake(o, kind, index):
    finish, seam, crease, weight = styles[kind]
    mesh = o.data
    mesh.calc_loop_triangles()
    # Weld positions across UV islands to ignore triangulation and split UV seams.
    points, remap = {}, []
    for v in mesh.vertices:
        p = model.reshape(o.matrix_world @ v.co,kind)
        key = tuple(round(a * 2000) for a in p)
        if key not in points: points[key] = p
        remap.append(key)
    adjacent = defaultdict(list)
    faces = []
    normals = defaultdict(list)
    for tri in mesh.loop_triangles:
        a,b,c = (remap[j] for j in tri.vertices)
        normal = (points[b] - points[a]).cross(points[c] - points[a])
        if normal.length_squared < 1e-14: continue
        normal.normalize()
        faces.append(((a,b,c),normal))
        for u,v in ((a,b),(b,c),(c,a)):
            normals[u].append(normal)
            adjacent[min(u,v),max(u,v)].append(normal)
    # Smooth the paint but preserve creases at hard changes in surface direction.
    vertices = {}
    for keys,n in faces:
        for k in keys:
            group = tuple(i for i,f in enumerate(normals[k]) if f.dot(n) >= .59)
            if (k,group) not in vertices:
                vertices[k,group] = len(shell.v)
                smoothed = sum((normals[k][i] for i in group),Vector()).normalized()
                shell.v.append(tuple(points[k]))
                shell.normals.append(tuple(smoothed))
                shell.finish.append(finish if body=="Prius" else model.finish(kind,points[k],finish))
            shell.idx.append(vertices[k,group])
    threshold = cos(radians(crease))
    for (a,b), ns in adjacent.items():
        length = (points[a] - points[b]).length
        if length < .0018: continue
        if len(ns) == 1: intensity = seam
        else:
            d = ns[0].dot(ns[1])
            if d > threshold or d < -.999: continue
            intensity = weight * min(1, .34 + 2.8 * (threshold-d))
        intensity *= min(1, .34+length*38)
        intensity *= model.trim_edges(index, points[a],points[b])
        if intensity < .11: continue
        if (a,b) not in lines or lines[a,b][0] < intensity:
            lines[a,b] = (intensity, tuple(points[a]), tuple(points[b]))

for i,o in enumerate(objects):
    kind = model.panel(i)
    if kind: bake(o,kind,i)
model.equipment(shell,wire)
for w,a,b in lines.values(): wire.stroke((a,b),w)
save(out/(body+".glb"), [shell,wire])
print(body, len(shell.idx)//3, "triangles,",len(wire.idx)//2,"strokes")
