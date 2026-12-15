"""Resculpt the licensed Prius mesh for the 2016 shape.

Toyota reference https://global.toyota/en/prius20th/evolution/4th/
Donor objects remain in their original glTF order. Edit the roof crown, shoulder
line, bumper volumes and glass as one cage so adjacent panels remain stitched.
Dimensions below are in meters, Y up. The axle centers stay 2.70 m apart.
"""
from math import exp
from bonnet import nose, insignia
from mathutils import Vector
from liftgate import hatch
from trim import trim

def panel(i):
    if i in {8,28,47,52,116,125}: return 'paint'
    if i in {7,24,25,37,106,120}: return 'glass'
    if i in {134,138,148,152}: return 'alloy'
    if i in {136,140,150,154}: return 'tyre'
    if i in {26,44,113,122,12,56}: return 'frame'
    if i in {1,2,11,14,15,103,119}: return 'skin'
    if i in {0,3,9,10,27,38,48,50,55,57,107,117,123}: return 'trim'
    return None

def step(a,b,x):
    t = max(0,min(1,(x-a)/(b-a)))
    return t*t*(3-2*t)

def reshape(v,kind=None):
    x,w,h = v
    x = x*.549 - .101
    y = h*.556
    z = -w*.555
    if kind in {"alloy","tyre"}: return Vector((x,h*.55,z))
    front = step(-1.56,-2.26,x)
    rear = step(1.57,2.107,x)
    x += .166*rear + .08*front
    if x < -1.51:
        z *= 1 - .041 * front
    # Lower the cowl and put the high point of the roof further forward.
    y -= step(.65,1.22,y) * (.018 + .078*exp(-((x-1.27)/.83)**2))
    y -= step(.1,-1.8,x) * step(.65,.97,y)*.027
    y -= step(-1.5,-2.16,x)*step(.58,.77,y)*.079
    x -= step(.95,1.42,y)*.02
    # Faceted D-pillar, lower rocker and kicked-up belt line.
    y -= step(.4,.83,y) * step(1.34,.95,y) * .04 * step(.7,-.9,x)
    y += step(.45,1.,y) * step(1.3,1.02,y) * .026 * step(.5,1.6,x)
    x += step(.48,1.,y) * step(1.28,1.04,y) * .09 * step(1.14,2.,x)
    if abs(z) > .63:
        d = step(.64,.85,abs(z))
        z += (1 if z>0 else -1)*d*step(-.87,-.74,x)*step(1.4,.97,x)*(
            .014*exp(-((y-.81-.069*x)/.066)**2)-.021*exp(-((y-.33-.05*x)/.095)**2))
    # Move the donor backing inside the new skins.
    y -= step(1.72,2.10,x)*step(.84,1.08,y)*.056
    x -= step(1.52,2.15,x)*.059
    y -= step(-1.33,-1.59,x)*step(.64,.80,y)*.066
    return Vector((x,y,z))

def trim_edges(i,a,b):
    mid=(a+b)*.5
    x,y,z=mid
    if i in {1,2,11,14,15,103,119}: return 0
    if i == 7 and y < 1.106: return 0
    if i in {52,56,57} and 1.22<x<1.73 and .70<y<.91: return 0
    if i in {8,9,10,56,52} and x < -1.58 and y > .57: return 0
    if i in {0,3,52,56,57,12} and x > 1.8: return 0
    if i in {26,44,113,122,56,57} and abs(z)<.59: return .24
    if i in {27,38,107,123}: return .54
    return 1.

def equipment(shell,wire):
    for side in (1,-1):
        nose(shell,wire,side)
        hatch(shell,wire,side)
    insignia(shell,wire,-225,56,-1)
    insignia(shell,wire,222.2,91.3,1)
    trim(shell,wire)
