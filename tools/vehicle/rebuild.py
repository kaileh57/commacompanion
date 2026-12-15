"""Rebuild one or all bodies from the pinned CC BY 4.0 meshes, or check the shipped GLBs.

    python3 tools/vehicle/rebuild.py --check
    python3 tools/vehicle/rebuild.py Prius
    python3 tools/vehicle/rebuild.py

The bake uses Blender 5.2.2 LTS and curl. Ordinary Android builds need neither.
"""
from argparse import ArgumentParser
from hashlib import sha256
from pathlib import Path
from struct import iter_unpack, unpack_from
from math import isfinite
import json
import os
import subprocess

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
STAGE = ROOT / "android/src/main/assets/stage"
SOURCES = json.loads((HERE / "sources.json").read_text())
MIRROR = "https://huggingface.co/datasets/allenai/objaverse/resolve/main/"


def glb(path):
    data = path.read_bytes()
    magic,version,total,size,chunk = unpack_from('<4sIII4s',data)
    assert magic == b'glTF' and version == 2 and total == len(data) and chunk == b'JSON'
    return json.loads(data[20:20+size]), memoryview(data)[28+size:]


def source(body):
    spec = SOURCES[body]
    cache = ROOT / '.work' / 'sources'
    cache.mkdir(exist_ok=True,parents=True)
    path = cache / (Path(spec['path']).stem[:8]+'.glb')
    if body == 'Prius' and (cache/'isidor.glb').is_file():
        path = cache/'isidor.glb'
    if not path.exists():
        pending = path.with_suffix('.partial')
        subprocess.run(['curl','-fsSL','--retry','3',MIRROR+spec['path'],'-o',pending],check=True)
        if sha256(pending.read_bytes()).hexdigest() != spec['sha256']:
            raise ValueError(f'Unexpected asset from mirror for {body}')
        pending.replace(path)
    if sha256(path.read_bytes()).hexdigest() != spec['sha256']:
        raise ValueError(f'{path} does not match the pinned source')
    meta = glb(path)[0]['asset']['extras']
    credits = (ROOT/'licenses/Vehicles.txt').read_text()
    assert meta['license'].startswith('CC-BY-4.0')
    assert all(meta[key] in credits for key in ('title','author','source'))
    return path


def verify(body):
    """Check the packed layouts expected by VehicleMesh.kt without starting an emulator."""
    doc,data = glb(STAGE/(body+'.glb'))
    names = ['chassis','chassis_wire']
    assert [item['name'] for item in doc['nodes']] == names
    assert [item['name'] for item in doc['meshes']] == names
    assert doc['buffers']==[dict(byteLength=len(data))]

    def view(index):
        spec = doc['accessors'][index]
        region = doc['bufferViews'][spec['bufferView']]
        offset = region['byteOffset']
        return spec,region,data[offset:offset+region['byteLength']]

    totals = []
    for i,mesh in enumerate(doc['meshes']):
        part, = mesh['primitives']
        assert part['mode']==[4,1][i]
        attrs = part['attributes']
        p,region,vertices = view(attrs['POSITION'])
        count = p['count']
        assert p['byteOffset']==0 and p['type']=='VEC3' and count > 0
        assert all(isfinite(v) for v, in iter_unpack('<f',vertices))
        if i==0:
            assert set(attrs)=={'POSITION','NORMAL','_FINISH'}
            assert region['byteStride']==28 and len(vertices)==count*28
            for key,offset in [('NORMAL',12),('_FINISH',24)]:
                a = view(attrs[key])[0]
                assert a['count']==count and a['byteOffset']==offset and a['bufferView']==p['bufferView']
            for x,y,z,a,b,c,finish in iter_unpack('<7f',vertices):
                assert abs(a*a+b*b+c*c-1)<.0001 and 0<finish<=1
                assert abs(x)<3 and -.04<y<2.1 and abs(z)<1.29
        else:
            assert set(attrs)=={'POSITION','_STROKE'} and len(vertices)==12*count
            weights,_,strength = view(attrs['_STROKE'])
            assert weights['count']==count and all(0<w<=1 for w, in iter_unpack('<f',strength))
        index,_,indices = view(part['indices'])
        step = (3,2)[i]
        assert index['componentType']==5125 and index['count']%step==0
        assert index['count']*4==len(indices) and max(indices.cast('I'))<count
        if i==1:
            for a,b in iter_unpack('<II',indices):
                assert vertices[12*a:12*a+12]!=vertices[12*b:12*b+12]
        totals.append(index['count']//step)
    print(f'{body:<10} {totals[0]:5} triangles  {totals[1]:5} lines  {len(data)//1024:4} KiB')


if __name__ == '__main__':
    cli = ArgumentParser(description=__doc__)
    cli.add_argument('--check',action='store_true',help='Validate without network access or Blender')
    cli.add_argument('bodies',nargs='*',help='One or more of '+', '.join(SOURCES))
    args = cli.parse_args()
    for name in args.bodies or SOURCES:
        if name not in SOURCES: cli.error('Unknown body '+name)
        if not args.check:
            subprocess.run([os.getenv('BLENDER','blender'),'-b','--python-exit-code','1',
                            '-P',HERE/'bake.py','--',name,source(name)],check=True)
        verify(name)
