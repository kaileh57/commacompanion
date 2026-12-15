"""Canted mirror housings, hatch antenna, stamped lower door and rear quarter seams."""
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from coachwork import Surface, path, ring, sheet


def trim(shell,wire):
    faces = [shell.idx[i:i+3] for i in range(0,len(shell.idx),3)]
    body = BVHTree.FromPolygons(shell.v,faces,all_triangles=True)
    for side in (1,-1):
        mirror(shell,wire,side)
        details(body,wire,side)
    antenna(body,shell,wire)


def mirror(shell,wire,s,dx=0,dy=0,dz=0):
    offset = Vector((dx,dy,dz*s))
    # Streamlined folded cross sections along the lateral axis.
    support = path([(-64,93.3,76.5,7.3,3.6),(-65,94,81,6,2.85),
                    (-67.5,96,85,4.4,2.4),(-69,98.5,89,3.8,2.6)])
    def base(u,v):
        x,y,z,dx,dy = support(u)
        a,b = ring(v)
        return Vector((x+a*dx,y+dy*b,z*s))+offset
    stem = Surface(shell,wire,base,-s)
    stem.paint(1,1,8,12,.15)
    stem.line(.57,[(0,.47),(.5,.47),(1,.47)])
    stem.line(.47,[(0,.76),(.5,.76),(1,.76)])
    housing = path([(-71,101,80.5,.4,.2),(-71,101,81.7,5.6,4.2),(-71,102,86,8.8,6.6),
                    (-71,103,92,9.45,7.35),(-70.5,103.5,98,8.91,6.69),
                    (-69.4,103.2,101.7,6,4.9),(-68.5,103,102.8,.3,.6)])
    def fairing(u,v):
        x,y,z,dx,dy = housing(u)
        a,b = ring(v)
        # Rear-facing edge turns flat at the glass.
        return Vector((x+dx*min(.72,a)+1.6*b,y+dy*b,s*z))+offset
    cover = Surface(shell,wire,fairing,-s)
    cover.paint(1,1,18,24,1.)
    cover.insert([(0,.88),(.6,.88),(1,.88)],[(0,.52),(.6,.52),(1,.52)],.14,n=18)
    cover.line(.96,[(0,.52),(.22,.52),(.53,.52),(.77,.52),(1,.52)])
    cover.line(.77,[(0,.24),(.28,.24),(.5,.24),(.77,.24),(1,.24)])
    cover.line(.82,[(0,.12),(.5,.12),(1,.12),(1,-.12),(.5,-.12),(0,-.12)],False,steps=12)
    cover.line(.73,[(.34,.575),(.51,.576),(.77,.574),(.9,.56)])
    cover.line(.5,[(.13,.75),(.4,.75),(.7,.75),(.91,.75)])


def details(body,wire,s):
    def stroke(w,coords,smooth=True):
        line = path(coords,smooth)
        points = []
        for j in range(9*(len(coords)-1)+1):
            x,y = line(j/(9*(len(coords)-1)))
            z = body.ray_cast(Vector((x/100,y/100,s*1.6)),Vector((0,0,-s)))[0]
            if z and abs(z[2]) > .48: points.append((x/100,y/100,z[2]+s*.003))
        if len(points) > 1: wire.stroke(points,w)
    stroke(.60,[(-193,18),(-187,18),(-182,19),(-178,22),(-178,30)])
    stroke(.58,[(-98,20),(-60,20),(5,21),(39,24),(62,31),(88,40)])
    stroke(.38,[(-91,23),(-50,24),(12,26),(43,30),(66,35),(93,46)])
    stroke(.35,[(-164,71),(-138,73),(-105,75),(-70,77),(-12,81),(56,85),(110,89),(165,92),(188,91)])
    stroke(.58,[(92,102.6),(121,103.9),(163,108.2),(184,109.7)])
    stroke(.43,[(151,114.8),(138,115.3),(121,117.6),(99,125.7)])
    stroke(.48,[(92,104),(112,109),(125,113.5),(143,115)])
    stroke(.54,[(-178,48),(-171,58),(-159,65),(-147,68),(-132,67),(-117,62),(-108,52)])
    if s>0:
        stroke(.58,[(118,88),(118,82),(118,79),(121,78),(134,78),(138,79.5),(139,86),
                    (138,90),(134,90.5),(121,89.6),(118,88),(118,85)])


def antenna(body,shell,wire):
    crown = body.ray_cast(Vector((1.014,2,0)),Vector((0,-1,0)))[0]
    def at(u,v):
        a,b = ring(u)
        return Vector((102+5.5*v+a*(9-8*v),100*crown.y-3+8.7*v-a*1.5*(1-v),b*(3-2.6*v)))
    sheet(shell,at,16,4,.81,-1)
    for phase in (0,.5):
        wire.stroke([tuple(at(phase,v/4)*.01) for v in range(5)],.65)
