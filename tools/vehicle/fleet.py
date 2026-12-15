"""Source-specific axis, scale, panel selection and mobile triangle budgets.

Object numbers follow Blender's glTF import order. The pack contains a number
of cars, of which only the minivan at indices 21–27 is used.
"""
from math import hypot
from mathutils import Vector
import bpy, bmesh
from hatchback import assemble
from fleet_trim import glass, apply


# Longitudinal axis in Blender world space, followed by displayed length (m).
axes = {
    'Sedan': (-98.04, 425.75, 4.51),
    'Hatchback': (-1, 0, 4.32),
    'Suv': (0, 1, 4.56),
    'Truck': (0, 1, 5.5),
    'Van': (-2.694, .902, 4.84),
}
# Preserve the boundaries between materials. This retains the outline of
# each lens and window without using any source textures or license plates.
parts = {
    'Sedan': {
        'paint': [0,2], 'trim': [1,7], 'glass': [3], 'lamp': [4,5,6,8],
        'alloy': [11,15,19,23], 'disc': [10,14,18,22],
        'tyre': [12,13,16,17,20,21,24,25]
    },
    'Hatchback': {'paint': [0], 'alloy': [1], 'tyre': [2]},
    'Suv': {
        'paint': [7,8,18], 'lamp': [0,2,5,16,20], 'frame': [12,14,22],
        'trim': [3,6,10,11,13,15,21,24], 'glass': [17],
        'alloy': [19], 'tyre': [23]
    },
    'Truck': {
        'paint': [5,6], 'frame': [2,3], 'glass': [1], 'lamp': [4],
        'tyre': [7,8,9], 'alloy': [10,11,12,13]
    },
    'Van': {'paint': [22], 'glass': [23], 'lamp': [24], 'alloy': [21,25,26,27]},
}
limits = {
    'Sedan': {i:490 for i in [10,14,18,22]},
    'Hatchback': {0:30500,1:9300,2:3950},
    'Suv': {0:600,2:320,5:420,6:350,7:1160,8:780,11:190,
            12:670,13:1080,14:5900,15:710,16:850,18:17700,19:9700,20:780,
            22:1100,23:3850,24:500},
    'Truck': {2:4200,3:3200,7:3190,8:1595,9:1600,10:3500,11:3400,12:3450,13:3000},
    'Van': {}
}


def simplify(o, budget):
    # Weld unused UV splits before collapsing edges. Preserve material boundaries
    # by working on the individual rigid parts, never the combined silhouette.
    if len(o.data.polygons) <= budget: return
    o.data = o.data.copy()
    edit = bmesh.new()
    edit.from_mesh(o.data)
    bmesh.ops.remove_doubles(edit,verts=list(edit.verts),dist=max(o.dimensions)*.000015 /
        max(o.matrix_world.to_scale()))
    edit.to_mesh(o.data)
    edit.free()
    mod = o.modifiers.new(name='Mobile',type='DECIMATE')
    mod.ratio = min(1.,budget/len(o.data.polygons))


class Fleet:
    def __init__(self, body, objects):
        self.body = body
        if body=="Hatchback": assemble(objects)
        self.groups = {i:kind for kind,ids in parts[body].items() for i in ids}
        u,v,length = axes[body]
        self.u,self.v = u/hypot(u,v), v/hypot(u,v)
        lo,hi = [float("inf")]*3,[float("-inf")]*3
        for i in self.groups:
            o = objects[i]
            matrix = o.matrix_world
            for vertex in o.data.vertices:
                for j,value in enumerate(self.rotate(matrix @ vertex.co)):
                    lo[j] = min(lo[j],value)
                    hi[j] = max(hi[j],value)
        self.center = Vector(((lo[0]+hi[0])/2,lo[1],(lo[2]+hi[2])/2))
        self.scale = length/(hi[0]-lo[0])
        for i,budget in limits[body].items(): simplify(objects[i],budget)
        deps = bpy.context.evaluated_depsgraph_get()
        for i in self.groups: objects[i] = objects[i].evaluated_get(deps)

    def rotate(self,p):
        x,y,z = p
        return Vector((self.u*x+self.v*y,z,self.v*x-self.u*y))

    def reshape(self,p,kind):
        point = (self.rotate(p)-self.center)*self.scale
        if self.body=='Truck' and kind=='alloy' and point.y>1.30:
            point.y = 1.30+(point.y-1.30)*.39
        return point

    def equipment(self,shell,wire):
        apply(self.body,shell,wire)

    def finish(self,kind,p,default):
        if self.body=='Hatchback' and kind=='paint' and glass(*p): return .16
        if self.body=='Truck' and kind=='alloy' and p.y>.84: return .37
        return default

    def panel(self,i):
        return self.groups.get(i)

    def trim_edges(self, i, a, b):
        length = (b-a).length
        x,y,z = (a+b)*.5
        kind = self.groups[i]
        if self.body == 'Hatchback' and kind == 'paint' and length < .015: return .35
        if self.body == 'Van' and kind=='alloy': return .68
        if self.body == 'Suv':
            if kind=='alloy': return .64 if abs(z)>.88 else .28
            if x < -1.83 and .25<y<.61 and abs(z)>.48 and kind=='paint': return .14
        if self.body == 'Truck':
            if kind=='tyre': return .57
            if kind=='alloy' and y<.84: return .69 if abs(z)>.75 else .23
            if abs(z)<.005 and x>2.57 and y>1.16: return 0
            if x>2.52 and .4<y<.65: return .81
        if kind in {'alloy','tyre','disc'}:
            if abs(z)<.64 or y>.95: return .22
            return .85 if length<.02 else 1.
        if kind == 'badge': return .7
        if y < .26 and abs(z)<.68: return .33
        return 1.
