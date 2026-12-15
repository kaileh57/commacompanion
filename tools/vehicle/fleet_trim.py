"""Restore fine trim lost when the source mesh uses texture-only details."""
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from coachwork import path, ring
from trim import mirror


def glass(x,y,z):
    # The Leaf is a single-material shell. Delineate glass at the stamped
    # window reveals, with separate cuts for windscreen, side and rear.
    r = abs(z)
    if r > .595 and x > -1.07+1.68*(y-.98) and x < 1.14 and .97+.067*x < y < 1.47-.025*x*x:
        return True
    if r < .665 and 1 < y and -1.26+.24*r*r < x < -.22+.125*r*r:
        return True
    return r < .58 and 1.08 < y and 1.45-.09*r*r < x < 1.94-.42*r*r


def apply(model,shell,wire):
    if model == 'Suv': return
    faces = [shell.idx[i:i+3] for i in range(0,len(shell.idx),3)]
    body = BVHTree.FromPolygons(shell.v,faces,all_triangles=True)
    for s in (1,-1):
        artist = Trim(s,body,wire)
        if model == 'Sedan':
            mirror(shell,wire,s,dx=14,dy=1,dz=4)
            artist.civic()
        elif model == 'Hatchback':
            mirror(shell,wire,s,dx=-2,dy=3,dz=1)
            artist.leaf()
        elif model == 'Truck': artist.ford()
        elif model == 'Van': artist.van()


class Trim:
    def __init__(self,side,body,wire):
        self.side,self.body,self.wire = side,body,wire

    def line(self,w,coords,roof=False,smooth=True):
        # Lay the seam on the actual surface. Stop the trace if a ray has
        # crossed an opening or hit a different panel behind a wheel well.
        curve = path(coords,smooth)
        samples = (len(coords)-1)*10
        s = self.side
        points = []
        for j in range(samples+1):
            x,y = curve(j/samples)*.01
            start,ray = ((x,3,y*s),(0,-1,0)) if roof else ((x,y,2*s),(0,0,-s))
            if roof=="rear": start,ray = (3,y,x*s),(-1,0,0)
            hit = self.body.ray_cast(Vector(start),Vector(ray))[0]
            if hit is not None: hit -= Vector(ray)*.003
            if hit is None or (points and (points[-1]-hit).length > .105):
                if len(points)>1: self.wire.stroke(points,w)
                points=[]
            if hit is not None: points.append(hit)
        if len(points)>1: self.wire.stroke(points,w)

    def handle(self,x,y):
        self.line(.69,[(x+u,y+v) for u,v in
            [(-9,-.7),(-7.1,1.5),(4.8,2.2),(8.7,1.1),(8.5,-1.1),(5,-1.8),(-5.7,-2.2),(-9,-.7)]])
        self.line(.41,[(x-5,y+.3),(x+5,y+.7)])
        self.line(.44,[(x+5,y-1.8),(x+5,y+2.)])

    def civic(self):
        self.line(.78,[(-85,92),(-90,84),(-91,65),(-89,43),(-83,29),(-76,27),(-40,27),
                       (8,27),(32,27),(40,29),(43,45),(42,68),(40,87),(40,99)])
        self.line(.54,[(-85,92),(-58,94),(-17,96),(40,99),(82,102),(133,109)])
        self.line(.44,[(41,99),(44,115),(47,132)])
        self.handle(26,88)
        self.line(.54,[(-199,31),(-171,42),(-134,55),(-97,65)],True)
        self.line(.56,[(-124,0),(-123,33),(-119,55),(-113,62),(-99,63)],True)
        self.line(.56,[(-35,0),(-34,32),(-31,55),(-27,58)],True)
        for cx in (-135.4,131.6):
            for radius,w in ((24,.75),(11.9,.37),(4,.79)):
                self.line(w,[(cx+a*radius,30.8+b*radius) for a,b in (ring(j/12) for j in range(13))])

    def leaf(self):
        self.line(.83,[(-103,96),(-78,114),(-48,130),(-21,140),(-3,144),(18,145),(29,145)])
        self.line(.92,[(-103,96),(-69,96),(-34,98),(19,104)])
        self.line(.58,[(19,104),(39,106),(79,111),(109,117),(122,125)])
        self.line(.74,[(43,145),(71,144),(96,143),(112,141),(124,140)])
        self.line(.89,[(-90,97),(-89,81),(-88,58),(-85,34),(-81,27),(-70,25),(-40,25),
                       (10,25),(23,25),(28,30),(29,64),(29,91),(31,104),(36,145)])
        self.line(.83,[(29,25),(57,26),(87,27),(97,33),(104,52),(115,74),(123,90),(119,105),(115,119)])
        self.line(.66,[(-134,84),(-103,89),(-72,92),(8,95),(80,101),(116,104),(149,107)])
        self.handle(13,89)
        self.handle(104,96)
        self.line(.82,[(-126,0),(-123,35),(-118,56),(-111,63),(-98,66),(-76,65),
                       (-47,63),(-24,61),(-20,53),(-21,25),(-22,0)],True)
        self.line(.53,[(-166,68),(-137,70),(-114,73),(-97,76)],True)
        self.line(.78,[(144,0),(144,28),(142,52),(149,56),(163,57),(180,54),(189,39),(194,0)],True)

    def ford(self):
        self.line(.92,[(-125,117),(-127,95),(-127,67),(-125,51),(-96,48),(-50,48),
                       (-19,48),(-10,52),(-10,78),(-10,122)])
        self.line(.87,[(-11,48),(26,48),(65,48),(76,52),(76,90),(77,123)])
        self.line(.62,[(-144,95),(-125,96),(-66,99),(4,100),(74,100)])
        self.line(.82,[(90,52),(91,88),(91,120),(122,122),(181,122),(239,122)])
        self.line(.71,[(-233,79),(-201,92),(-166,94),(-139,95)])
        self.line(.72,[(-268,0),(-266,44),(-264,68),(-257,79),(-218,83),(-173,83),(-139,79)],True)
        self.line(.56,[(-148,0),(-147,41),(-143,69),(-134,79)],True)
        self.line(.87,[(-132,111),(-108,112),(-70,113),(-48,121),(-13,121),(55,121),(69,124)])
        self.handle(-27,104)
        self.handle(63,105)
        self.line(.64,[(99,100),(166,100),(218,100),(243,100)])
        # Trace both faces of the C-shaped rear lamp around the bed corner.
        self.line(.84,[(263,112),(247,112),(243,109),(243,77),(246,72),(263,72)])
        self.line(.52,[(264,106),(249,106),(248,105),(248,94),(250,93),(263,93)],smooth=False)
        self.line(.52,[(264,87),(249,87),(248,85),(248,79),(250,78),(263,78)],smooth=False)
        self.line(.88,[(89,112),(78,112),(77,110),(77,74),(78,72),(88.5,72)],"rear",False)
        self.line(.63,[(89,106),(81,106),(81,93),(89,93)],"rear",False)
        self.line(.63,[(89,87),(81,87),(81,78),(89,78)],"rear",False)

        # The gate closes at 66 cm. Below it the step projects another 10 cm.
        self.line(.82,[(73,119),(73,70),(72,67),(69,66.6),(0,66.6)],"rear",False)
        self.line(.48,[(18,104),(62,104),(65,102),(65,77),(63,75),(0,75)],"rear",False)
        self.line(.76,[(0,114),(12,114),(13,113),(12,107),(10,106),(0,106)],"rear",False)
        self.line(.47,[(0,111),(8,111)],"rear",False)
        self.line(.55,[(0,101),(7,100),(10,97),(7,94),(0,93)],"rear")
        self.line(.52,[(0,57.5),(14,57.5),(15,56.5),(15,49),(14,48),(0,48)],"rear",False)
        self.line(.6,[(31,57.5),(77,57.5),(80,56.5),(80,55),(31,55)],"rear",False)
        self.line(.51,[(60,50),(74,50),(73,47),(60,47),(60,50)],"rear",False)
        self.line(.78,[(0,130),(57,130),(67,132),(67,158),(63,164),(0,165)],"rear",False)
        self.line(.36,[(22,131),(22,161)],"rear")

    def van(self):
        for cx in (-156.1,142.15):
            for r,w in ((14.7,.47),(19.8,.86),(21.1,.47),(31.8,.46)):
                self.line(w,[(cx+a*r,33.4+b*r) for a,b in (ring(j/12) for j in range(13))])
            self.line(.5,[(cx+a*4.8,33.4+b*4.8) for a,b in (ring(j/9) for j in range(10))])
