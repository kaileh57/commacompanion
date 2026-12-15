"""Spline and surface tools for the studio bake. Input drawings are in centimeters."""
from math import pi, sin, cos, floor
from mathutils import Vector


def spline(points, t):
    """Catmull–Rom with linearly extrapolated tangents on open ends."""
    i = min(len(points)-2, max(0, floor(t)))
    t -= i
    b,c = points[i:i+2]
    a = points[i-1] if i else b*2-c
    d = points[i+2] if i+2 < len(points) else c*2-b
    return b + (c-a + (a*2-b*5+c*4-d + ((b-c)*3+d-a)*t)*t)*(.5*t)


def path(points, smooth=True):
    points = list(map(Vector,points))
    def at(t):
        p = t*(len(points)-1)
        if smooth: return spline(points,p)
        i = min(len(points)-2,max(0,floor(p)))
        return points[i].lerp(points[i+1], p-i)
    return at


def loft(rows):
    # Interpolate up a succession of cross sections. Row zero is at the sill.
    ribs = [list(map(Vector,row)) for row in rows]
    def at(u,v):
        i = min(len(ribs)-2, max(0, floor(v)))
        start = max(i-1,0)
        return spline([spline(row,u) for row in ribs[start:i+3]],v-start)
    return at


def normal(f, u, v):
    return (f(u+.001,v)-f(u-.001,v)).cross(f(u,v+.001)-f(u,v-.001)).normalized()


def sheet(mesh, f, width, height, finish, facing=1):
    base = len(mesh.v)
    stride = width + 1
    for j in range(height+1):
        for i in range(width+1):
            u,v = i/width,j/height
            mesh.v.append(tuple(f(u,v) * .01))
            n = normal(f,u,v)
            if not n.length_squared:
                # A patch can collapse to a point where the two lens contours meet.
                n = normal(f,u+.016*(.5-u),v+.016*(.5-v))
            mesh.normals.append(tuple(n*facing))
            mesh.finish.append(finish)
            if i and j:
                a = base+(j-1)*stride+i-1
                b,c,d = a+1,a+stride+1,a+stride
                mesh.idx.extend([a,b,c,a,c,d] if facing==1 else [a,c,b,a,d,c])


class Surface:
    """Draw panel seams, inserts and lights on the same parametric skin as the paint."""
    def __init__(self, shell, wire, position, facing):
        self.shell,self.wire,self.f,self.side = shell,wire,position,facing

    def at(self, u, v, height=0):
        coord = self.f(u,v)
        if height: coord += normal(self.f,u,v)*(height*self.side)
        return coord

    def paint(self, u1, v1, nx, ny, finish=1.):
        sheet(self.shell, lambda u,v: self.f(u*u1,v*v1),nx,ny,finish,self.side)

    def line(self, weight, points, smooth=True, height=.16, steps=5):
        curve = path(points,smooth)
        n = steps*(len(points)-1)
        self.wire.stroke([tuple(self.at(*curve(i/n),height)*.01) for i in range(n+1)], weight)

    def insert(self, top, bottom, finish=.08, smooth=True, height=.24, n=24, m=4):
        a,b = path(top,smooth),path(bottom,smooth)
        def at(u,v):
            return self.at(*b(u).lerp(a(u),v),height)
        # Orient the insert with the panel, even when tracing its contour backwards.
        u,v = a(.5).lerp(b(.5),.5)
        sign = 1 if normal(at,.5,.5).dot(normal(self.f,u,v)) >= 0 else -1
        sheet(self.shell,at,n,m,finish,self.side*sign)


def ring(angle):
    return (cos(2*pi*angle),sin(2*pi*angle))
