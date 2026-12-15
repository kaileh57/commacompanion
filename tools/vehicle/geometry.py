"""Small, dependency-free glTF writer. Model coordinates are meters, Y up, nose at -X."""
from array import array
import json, struct
from math import dist

class Mesh:
    def __init__(self,name,lines=False):
        self.name=name
        self.lines=lines
        self.v=[]
        self.idx=[]
        self.strength=[]
        self.normals=[]
        self.finish=[]
    def stroke(self,points,weight=.65,closed=False):
        if closed: points=[*points,points[0]]
        start=len(self.v)
        self.v.extend(points)
        self.strength.extend([weight]*len(points))
        for i in range(start,len(self.v)-1):
            if dist(self.v[i],self.v[i+1]) > .00005: self.idx.extend((i,i+1))

    def compact(self):
        # Remove degenerate faces at lens tips and unreferenced vertices. Avoid tiny
        # normals which would otherwise turn into NaNs in the Fresnel pass.
        from mathutils import Vector
        indices = self.idx
        if not self.lines:
            indices = []
            for i in range(0,len(self.idx),3):
                a,b,c = self.idx[i:i+3]
                va,vb,vc = (Vector(self.v[k]) for k in (a,b,c))
                n = (vb-va).cross(vc-va)
                if n.length_squared < 1e-16: continue
                for k in (a,b,c):
                    if Vector(self.normals[k]).length_squared < .999:
                        self.normals[k] = tuple(n.normalized())
                indices.extend((a,b,c))
        live = dict.fromkeys(indices)
        remap = {old:i for i,old in enumerate(live)}
        self.idx = [remap[k] for k in indices]
        for data in [self.v,self.normals,self.finish,self.strength]:
            if data: data[:] = [data[k] for k in live]

def save(path,meshes):
    data=bytearray()
    doc=dict(asset=dict(version='2.0',generator='comma studio'),scene=0,scenes=[dict(nodes=[])],
        nodes=[],meshes=[],bufferViews=[],accessors=[],materials=[])
    def view(payload, stride=0, indices=False):
        spec=dict(buffer=0, byteOffset=len(data), byteLength=len(payload), target=34963 if indices else 34962)
        if stride: spec['byteStride']=stride
        doc['bufferViews'].append(spec)
        data.extend(payload)
        return len(doc['bufferViews'])-1

    def accessor(source, count, kind, offset=0, integer=False, bounds=None):
        spec=dict(bufferView=source, componentType=5125 if integer else 5126, byteOffset=offset,
                  count=count, type=kind)
        if bounds is not None:
            spec.update(min=list(map(min,zip(*bounds))), max=list(map(max,zip(*bounds))))
        doc['accessors'].append(spec)
        return len(doc['accessors'])-1

    def attributes(mesh):
        # Interleave the body exactly as Filament consumes it: float3 POSITION,
        # float3 NORMAL, float _FINISH. Keep portable glTF LINES for the outline.
        n=len(mesh.v)
        if mesh.lines:
            points=view(array('f',(x for v in mesh.v for x in v)).tobytes())
            weights=view(array('f',mesh.strength).tobytes())
            return {'POSITION':accessor(points,n,'VEC3',bounds=mesh.v),
                    '_STROKE':accessor(weights,n,'SCALAR')}
        data=array('f')
        for p,normal,finish in zip(mesh.v,mesh.normals,mesh.finish):
            data.extend((*p,*normal,finish))
        vertex=view(data.tobytes(),stride=28)
        return {'POSITION':accessor(vertex,n,'VEC3',bounds=mesh.v),
                '_FINISH':accessor(vertex,n,'SCALAR',offset=24),
                'NORMAL':accessor(vertex,n,'VEC3',offset=12)}

    for mesh in meshes:
        mesh.compact()
        if not mesh.v: continue
        i=len(doc['nodes'])
        doc['nodes'].append(dict(name=mesh.name,mesh=i))
        doc['scenes'][0]['nodes'].append(i)
        attrs=attributes(mesh)
        index_view=view(array('I',mesh.idx).tobytes(), indices=True)
        indices=accessor(index_view,len(mesh.idx),'SCALAR',integer=True)
        color=[.05,.06,.08,1] if mesh.normals else [.75,.8,.9,1] if mesh.lines else [.012,.016,.021,1]
        doc['materials'].append(dict(name=mesh.name,doubleSided=True,pbrMetallicRoughness=dict(
            baseColorFactor=color,roughnessFactor=.42,metallicFactor=.55 if mesh.normals else 0)))
        primitive=dict(mode=1 if mesh.lines else 4,attributes=attrs,indices=indices,material=i)
        doc['meshes'].append(dict(name=mesh.name,primitives=[primitive]))
    doc['buffers']=[dict(byteLength=len(data))]
    meta=json.dumps(doc,separators=(',',':')).encode()
    meta+=b' '*(-len(meta)%4)
    with open(path,'wb') as out:
        out.write(struct.pack('<4sIIII',b'glTF',2,28+len(meta)+len(data),len(meta),0x4e4f534a))
        out.write(meta+struct.pack('<II',len(data),0x004e4942)+data)
