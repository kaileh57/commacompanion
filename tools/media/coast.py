"""Generate the synchronized demo cameras in Blender. No third party footage or personal data."""
import bpy, math, os, random, sys
from mathutils import Vector
from math import sin, cos, pi
random.seed(22)
args=sys.argv[sys.argv.index('--')+1:]
lens=args[0]
out=os.path.abspath(args[1])+'/'+lens
bpy.ops.wm.read_factory_settings(use_empty=True)
scene=bpy.context.scene
scene.render.engine='BLENDER_EEVEE'
scene.eevee.taa_render_samples=8
scene.render.resolution_x=960
scene.render.resolution_y=540
scene.render.resolution_percentage=100
scene.render.fps=24
scene.render.image_settings.file_format='PNG'
scene.render.image_settings.compression=10
scene.frame_start=1
scene.frame_end=384
scene.view_settings.view_transform='AgX'
scene.view_settings.look='AgX - Medium High Contrast'
scene.render.filepath=out
scene.render.use_persistent_data=True
scene.world=bpy.data.worlds.new('Pacific sky')
scene.world.use_nodes=True
tree=scene.world.node_tree
tex=tree.nodes.new('ShaderNodeTexCoord')
sep=tree.nodes.new('ShaderNodeSeparateXYZ')
ramp=tree.nodes.new('ShaderNodeValToRGB')
ramp.color_ramp.elements[0].position=0
ramp.color_ramp.elements[0].color=(1.0,.766,.52,1)
ramp.color_ramp.elements[1].position=.42
ramp.color_ramp.elements[1].color=(.136,.4,.74,1)
ramp.color_ramp.elements.new(.147).color=(.53,.717,.86,1)
tree.links.new(tex.outputs['Normal'],sep.inputs[0])
neg=tree.nodes.new('ShaderNodeMath')
neg.operation='MULTIPLY'
neg.inputs[1].default_value=-1
tree.links.new(sep.outputs['Z'],neg.inputs[0])
tree.links.new(neg.outputs[0],ramp.inputs[0])
tree.links.new(ramp.outputs[0],tree.nodes['Background'].inputs[0])
tree.nodes['Background'].inputs[1].default_value=1.1
bpy.ops.object.light_add(type='SUN',location=(30,100,110))
sun=bpy.context.object
sun.data.energy=4.2
sun.data.angle=.046
sun.data.color=(1,.76,.56)
sun.rotation_euler=Vector((.72,-.6,-.46)).to_track_quat('-Z','Y').to_euler()
def mat(name,color,shine=.72):
    m=bpy.data.materials.new(name)
    m.diffuse_color=(*color,1)
    m.roughness=shine
    m.use_nodes=True
    bsdf=m.node_tree.nodes.get('Principled BSDF')
    bsdf.inputs['Base Color'].default_value=(*color,1)
    bsdf.inputs['Roughness'].default_value=shine
    return m
def make(name,verts,faces,paint,parent=None):
    mesh=bpy.data.meshes.new(name)
    mesh.from_pydata(verts, [], faces)
    mesh.materials.append(paint)
    obj=bpy.data.objects.new(name,mesh)
    scene.collection.objects.link(obj)
    if parent: obj.parent=parent
    return obj
def cube(loc,size,m,rounding=0,parent=None):
    vs=[(x*size[0]/2,y*size[1]/2,z*size[2]/2) for z in [-1,1] for y in [-1,1] for x in [-1,1]]
    obj=make('Part',vs,[(0,2,3,1),(4,5,7,6),(0,1,5,4),(1,3,7,5),(3,2,6,7),(2,0,4,6)],m,parent)
    obj.location=loc
    if rounding:
        mod=obj.modifiers.new('Radius','BEVEL')
        mod.width=rounding
        mod.segments=3
    return obj
def cone(loc,r1,r2,h,m,sides=9):
    vs=[(loc[0]+r*cos(a*2*pi/sides),loc[1]+r*sin(a*2*pi/sides),loc[2]+u*h)
        for u,r in enumerate([r1,r2]) for a in range(sides)]
    fs=[(i,(i+1)%sides,(i+1)%sides+sides,i+sides) for i in range(sides)]
    return make('Tree',vs,fs,m)
def center(y):return 12*sin(y*.016)-9*sin(y*.025)+.054*y
def slope(y):return center(y+.5)-center(y-.5)
def ribbon(a,b,w1,w2,z,m):
    vs=[(center(y)+x,y,z) for y in range(a,b+1) for x in (w1,w2)]
    return make('Strip',vs,[(i,i+1,i+3,i+2) for i in range(0,len(vs)-2,2)],m)
stone=mat('Stone',(.21,.21,.225))
gray=mat('Steel',(.43,.44,.49))
road=mat('Asphalt',(.071,.076,.086))
white=mat('Paint',(.83,.84,.815))
gold=mat('Stripe',(.94,.54,.035))
grass=mat('Hill',(.258,.25,.131))
earth=mat('Rock',(.18,.145,.107))
trees=[mat('Cypress',c) for c in [(.048,.101,.062),(.039,.089,.062),(.085,.125,.08),(.12,.17,.09)]]
leaves=mat('Sage',(.284,.332,.136))
water=mat('Ocean',(.056,.26,.382),.22)
dark=mat('Rubber',(.014,.016,.022))
glass=mat('Glass',(.029,.062,.095),.14)
red=mat('Tail lamp',(.922,.019,.006))
blue=mat('Blue',(.06,.17,.32))
cube((-300,240,-15),(1800,1800,2),water)
for layer in range(4):
    sky=mat('Haze',(.16+layer*.068,.226+layer*.082,.304+layer*.063))
    vertices=[]
    for i in range(170):
        x=(i-84)*13
        y=528+layer*74
        z=(.45+.35*sin(x*.043+layer)+.43*cos(x*.031-layer))*30+layer*24+random.uniform(-4,4)
        vertices.extend([(x,y,-22),(x,y,z)])
    make('Headland',vertices,[(i,i+1,i+3,i+2) for i in range(0,len(vertices)-2,2)],sky)
for a,b in [(-180,520)]:
    ribbon(a,b,-6.1,6.1,-.07,stone)
    ribbon(a,b,-5.4,5.4,0,road)
    for off in [-4.85,4.85]: ribbon(a,b,off-.072,off+.072,.006,white)
    for off in [-.084,.084]:ribbon(a,b,off-.056,off+.056,.006,gold)
    for j in range(a,b,10):
        for off in [-2.5,2.5]: ribbon(j,j+4,off-.052,off+.052,.007,white)
    ribbon(a,b,5.25,29,-.09,grass)
    vs=[]
    for y in range(a,b+1,4):
        for x in range(10,110,4):
            h=(x-10)*(.39+.236*sin(y*.09+x*.043)+.1*cos(y*.19))+random.uniform(-.84,.84)
            vs.append((x+center(y),y,h-.22))
    make('Hills',vs,[(i,i+1,i+26,i+25) for i in range(len(vs)-25) if i%25!=24],grass)
for side in [-1,1]:
    for z in [.45,.69]:
        ribbon(-180,520,side*5.46,side*5.61,z,gray)
        vs=[(center(y)+side*5.46,y,z+v) for y in range(-180,521) for v in [-.101,0]]
        make('Guard rail',vs,[(i,i+1,i+3,i+2) for i in range(0,len(vs)-2,2)],gray)
    for y in range(-180,520,5):
        cube((center(y)+side*5.56,y,.35),(.156,.18,.79),stone)
        if y%20==0: cube((center(y)+side*5.48,y,.75),(.11,.09,.13),white)
for i in range(750):
    y=random.uniform(-140,500)
    x=random.uniform(6.5,34)
    r=random.uniform(.46,1.94)
    z=max(x-11,0)*.3-.21
    h=r*random.uniform(3,6)
    cone((center(y)+x,y,z),.14,.111,h*.68,earth,6)
    color=random.choice(trees)
    for j in range(3):
        cone((center(y)+x,y,z+h*(.21+.18*j)),r*(1-.21*j),.02,h*.5,color)
for y in range(-150,490,38):
    x=center(y)+5.8
    cone((x,y,0),.104,.063,8,gray)
    cube((x-1.48,y,7.99),(3.1,.121,.122),gray)
    cube((x-3.02,y,7.93),(1,.42,.19),stone,.08)
for y in [104,250,342]:
    x=center(y)+6.42
    cube((x,y,1.6),(.15,.14,3.3),gray)
    cube((x,y,3.1),(1.8,.11,1.8),gold,.05).rotation_euler[1]=pi/4
    for i in range(2):
        cube((x-.15,y-.071,3.1+.3*(1 if i else -1)),(.18,.04,.91),dark).rotation_euler[1]=(.84 if i else -.84)
def rig():
    obj=bpy.data.objects.new('Rig',None)
    scene.collection.objects.link(obj)
    return obj
def animate(root,start,offset,velocity,turn=0):
    for i in range(1,389,4):
        y=start+(i-1)/24*velocity
        root.location=(center(y)+offset,y,0)
        root.rotation_euler=(0,0,-math.atan(slope(y))+turn)
        root.keyframe_insert('location',frame=i)
        root.keyframe_insert('rotation_euler',frame=i)
for i,(start,offset,velocity,paint) in enumerate([(29,3.71,16,white),(62,1.21,17.5,blue),(46,-1.32,-19,gray),
        (162,-3.77,-16,white),(244,-1.27,-21,red),(325,-3.75,-19,blue),(488,-1.23,-17,white)]):
    root=rig()
    cube((0,0,.654),(1.81,4.3,.79),paint,.236,root)
    cube((0,-.06,1.081),(1.62,2.71,.92),glass,.34,root)
    cube((0,-.12,1.517),(1.394,2.14,.091),paint,.038,root)
    cube((0,-2.149,.694),(.43,.037,.196),white,.01,root)
    for side in [-1,1]:
        cube((.61*side,-2.094,.808),(.506,.14,.145),red,.05,root)
        cube((.61*side,2.094,.791),(.48,.15,.165),white,.05,root)
        for yd in [-1.42,1.42]:cube((.788*side,yd,.333),(.304,.656,.653),dark,.145,root)
    animate(root,start,offset,velocity,pi if velocity<0 else 0)
host=rig()
animate(host,0,3.65,16.5)
if lens=='driver':
    cloth=mat('Seats',(.116,.124,.128))
    cube((0,-1,1.627),(1.89,3.7,.115),dark,.055,host)
    cube((0,-1,.17),(1.89,3.7,.152),dark,.055,host)
    cube((0,-2.34,.636),(1.826,.42,.863),cloth,.14,host)
    for s in [-1,1]:
        for y in [-1.5,-2.31]:cube((.919*s,y,.99),(.168,.206,1.48),dark,.065,host)
        cube((.962*s,-1,.51),(.136,3.3,.56),dark,.04,host)
        cube((.5*s,-1.196,.813),(.704,.356,.891),cloth,.166,host)
        cube((.502*s,-1.178,1.361),(.431,.241,.332),dark,.108,host)
        cube((.5*s,-.916,.454),(.687,.829,.204),dark,.092,host)
        cube((.55*s,-2.26,1.106),(.361,.211,.32),cloth,.085,host)
    bpy.ops.mesh.primitive_torus_add(major_radius=.204,minor_radius=.022,major_segments=44,minor_segments=10)
    obj=bpy.context.object
    obj.parent=host
    obj.location=(-.476,-.442,.835)
    obj.rotation_euler[0]=1.28
    obj.data.materials.append(dark)
    cube((-.476,-.449,.843),(.32,.074,.103),dark,.026,host)
else:
    cube((0,1.4,.661),(1.854,1.65,.295),blue,.124,host)
camera=bpy.data.cameras.new('Camera')
cam=bpy.data.objects.new('Camera',camera)
scene.collection.objects.link(cam)
cam.parent=host
cam.location=(0,.21,1.405)
cam.rotation_euler=((1.24 if lens=='driver' else 1.513),0,pi if lens=='driver' else 0)
camera.lens={'road':30,'wide':16,'driver':11}[lens]
scene.camera=cam
if 'test' in args:
    scene.render.filepath=out+'.png'
    bpy.ops.render.render(write_still=True)
else:bpy.ops.render.render(animation=True)
