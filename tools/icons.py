"""Convert a small subset of lucide-static 0.541.0 into Android vector drawables."""
from pathlib import Path
import xml.etree.ElementTree as ET
from sys import argv
names = """
wifi wifi-off signal chevron-down chevron-right navigation camera
crown radio cpu car-front route map-pin tablet-smartphone
settings-2 hard-drive cloud circle-check triangle-alert zap thermometer
sun-moon bluetooth video flag bookmark bookmark-check star
star-off database download cloud-upload locate-fixed map arrow-up
arrow-left arrow-up-left corner-up-left corner-up-right power refresh-cw key-round
scan-line scan qr-code waypoints gauge git-branch volume-2
volume-x pause play search x check plus
trash-2 ellipsis list-filter clock-3 smartphone car send
external-link activity eye radar github vibrate info
sliders-horizontal layers file-text
""".split()
def path(el):
    tag=el.tag.split('}')[-1]
    x,y,w,h,rx,cx,cy,r=[float(el.get(k,0)) for k in ('x','y','width','height','rx','cx','cy','r')]
    if tag=='path':return el.get('d')
    if tag=="ellipse":
        ry=float(el.get("ry"))
        return f"M{cx-rx} {cy}a{rx} {ry} 0 1 1 {2*rx} 0a{rx} {ry} 0 1 1 {-2*rx} 0Z"
    if tag=='circle':return f'M{cx-r} {cy}a{r} {r} 0 1 1 {2*r} 0a{r} {r} 0 1 1 {-2*r} 0Z'
    if tag=='line':return f'M{el.get("x1")} {el.get("y1")}L{el.get("x2")} {el.get("y2")}'
    if tag in ['polygon','polyline']:return 'M'+el.get('points')+('Z' if tag=='polygon' else '')
    if tag=='rect':
        rx=min(rx,w/2,h/2)
        return f'M{x+rx} {y}h{w-rx*2}q{rx} 0 {rx} {rx}v{h-rx*2}q0 {rx} {-rx} {rx}h{-w+rx*2}q{-rx} 0 {-rx} {-rx}v{-h+rx*2}q0 {-rx} {rx} {-rx}Z'
    raise ValueError(tag)
for n in names:
    source=Path(argv[1])/(n+'.svg')
    if not source.exists():
        print('Not available',n)
        continue
    result='<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
    for el in ET.parse(source).getroot():
        fill='#FFFFFFFF' if n in ['navigation','navigation-2','play','pause','mouse-pointer-2'] else '#00000000'
        result+=f'    <path android:pathData="{path(el)}" android:strokeColor="#FFFFFFFF" android:strokeWidth="1.75" android:strokeLineCap="round" android:strokeLineJoin="round" android:fillColor="{fill}"/>\n'
    Path('android/src/main/res/drawable/ic_'+n.replace('-','_')+'.xml').write_text(result+'</vector>\n')
