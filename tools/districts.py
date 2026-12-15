"""City footprints for the synthetic, offline navigation map."""
import json, math, random
from pathlib import Path
random.seed(29)
def geo(x,y):
    return [round(-122.4172+x/87911,6),round(37.7704+y/111195,6)]
def rectangle(x,y,w,h):
    cut=min(w,h)*.11
    return [geo(x+u,y+v) for u,v in [(0,0),(w,0),(w,h-cut),(w-cut,h),(0,h),(0,0)]]
buildings=[]
for x in range(-2400,1920,80):
    for y in range(-1600,4800,160):
        if -320<=x<-80 and 0<=y<320 or 160<=x<480 and 480<=y<640 or 640<=x<960 and 960<=y<1600:continue
        if random.random()<.1:continue
        n=random.choice([2,2,3,4])
        for i in range(n):
            width=random.randrange(31,64)
            depth=random.randrange(18,150//n)
            buildings.append([rectangle(x+random.randrange(9,74-width),y+11+i*148/n,width,depth)])
obj={'type':'Feature','properties':{},'geometry':{'type':'MultiPolygon','coordinates':buildings}}
Path('android/src/main/assets/blocks.geojson').write_text(json.dumps(obj,separators=(',',':')))
