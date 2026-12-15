"""Reassemble the four indexed chunks of the single-material electric hatchback."""
import bpy, bmesh


def assemble(objects):
    bm = bmesh.new()
    # Apply the complete transform, including the rotation on the glTF root.
    for obj in objects:
        part = obj.data.copy()
        part.transform(obj.matrix_world)
        bm.from_mesh(part)
        bpy.data.meshes.remove(part)
    bmesh.ops.remove_doubles(bm,verts=list(bm.verts),dist=.0002)
    components = []
    for v in bm.verts:
        if v.tag: continue
        v.tag = True
        group = [v]
        for current in group:
            for edge in current.link_edges:
                other = edge.other_vert(current)
                if not other.tag:
                    other.tag = True
                    group.append(other)
        components.append(group)
    components.sort(key=len,reverse=True)
    assert len(components)==9
    # Split by connectivity rather than primitive ID. Preserve the four wheels
    # and tires as different finishes even though the source only has one material.
    for i,group in enumerate(components):
        for vert in group:
            for face in vert.link_faces:
                face.material_index = 0 if i==0 else 1 if i<=4 else 2
    objects.clear()
    for ix,name in enumerate(('Body','Rims','Tyres')):
        part = bm.copy()
        bmesh.ops.delete(part, geom=[f for f in part.faces if f.material_index!=ix], context='FACES')
        mesh = bpy.data.meshes.new(name)
        part.to_mesh(mesh)
        part.free()
        obj = bpy.data.objects.new(name,mesh)
        bpy.context.collection.objects.link(obj)
        objects.append(obj)
    bm.free()
    bpy.context.view_layer.update()
