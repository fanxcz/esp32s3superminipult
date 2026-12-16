"""Blender 5: product illustration, not an electrical drawing.
blender -b --factory-startup -P hardware/art/render_pult.py
"""
import math
import os
from pathlib import Path
import bpy
from mathutils import Vector

out = Path(os.environ.get("PULT_OUT", "dist/art")).resolve()
out.mkdir(parents=True, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
s = bpy.context.scene
s["author"] = "fanxcz"
s.render.engine = "CYCLES"
s.cycles.samples = 18
s.cycles.use_denoising = True
s.render.film_transparent = True
s.render.image_settings.file_format = "PNG"
s.render.image_settings.color_mode = "RGBA"
s.render.resolution_percentage = 100
s.view_settings.view_transform = "AgX"
s.world = bpy.data.worlds.new("Softbox")
s.world.color = (.32,.38,.48)


def mat(name, rgb, metal=0, rough=.32, glow=0):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    shader = m.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = (*rgb,1)
    shader.inputs["Metallic"].default_value = metal
    shader.inputs["Roughness"].default_value = rough
    if glow:
        shader.inputs["Emission Color"].default_value = (*rgb,1)
        shader.inputs["Emission Strength"].default_value = glow
    return m


pcb = mat("Marine solder mask",(.012,.053,.08),.5)
chip = mat("Graphite",(.012,.017,.024))
gold = mat("ENIG",(.94,.5,.115),.83,.24)
tin = mat("Brushed aluminium",(.48,.58,.69),.86)
ink = mat("Silkscreen",(.74,.87,.96))
mint = mat("Sea glass",(.03,.85,.67),.25,.25,.25)
violet = mat("Ceramic",(.34,.21,.9),.3)
lime = mat("LED",(.53,1,.1),0,.22,2)
shadow = mat("Black",(.001,.002,.003))


def part(name, pos, size, material, edge=.08, round_part=False):
    if round_part:
        bpy.ops.mesh.primitive_cylinder_add(vertices=40, radius=.5, depth=1, location=pos)
    else:
        bpy.ops.mesh.primitive_cube_add(size=1, location=pos)
    ob=bpy.context.object
    ob.name=name
    ob.dimensions=size
    bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
    ob.data.materials.append(material)
    if edge:
        bevel=ob.modifiers.new("Soft edge","BEVEL")
        bevel.width=edge
        bevel.segments=4
        ob.modifiers.new("Normals","WEIGHTED_NORMAL")
    return ob


def stroke(points, material, width=.06):
    curve=bpy.data.curves.new("Route","CURVE")
    curve.dimensions="3D"
    curve.bevel_depth=width
    curve.bevel_resolution=4
    curve.use_fill_caps=True
    line=curve.splines.new("POLY")
    line.points.add(len(points)-1)
    for p,co in zip(line.points,points):
        p.co=(*co,1)
    ob=bpy.data.objects.new("Route",curve)
    s.collection.objects.link(ob)
    curve.materials.append(material)


def label(txt,x,y,z,size,material=ink):
    bpy.ops.object.text_add(location=(x,y,z))
    ob=bpy.context.object
    ob.data.body=txt
    ob.data.align_x="CENTER"
    ob.data.align_y="CENTER"
    ob.data.size=size
    ob.data.extrude=.01
    ob.data.materials.append(material)


def light(pos,color,power,size):
    bpy.ops.object.light_add(type="AREA",location=pos)
    ob=bpy.context.object
    ob.data.energy=power
    ob.data.size=size
    ob.data.color=color
    ob.rotation_euler=(-Vector(pos)).to_track_quat("-Z","Y").to_euler()


def camera(pos,scale):
    bpy.ops.object.camera_add(location=pos)
    s.camera=bpy.context.object
    s.camera.rotation_euler=(Vector((0,0,.5))-Vector(pos)).to_track_quat("-Z","Y").to_euler()
    s.camera.data.type="ORTHO"
    s.camera.data.ortho_scale=scale


def render(name,w,h):
    s.render.resolution_x=w
    s.render.resolution_y=h
    s.render.filepath=str(out/(name+".png"))
    bpy.ops.render.render(write_still=True)


light((-16,-10,28),(1,.96,.91),9500,17)
light((22,7,9),(.25,.65,1),7000,12)
light((-14,20,7),(.26,1,.75),6000,10)
camera((19,-30,37),34)
part("SuperMini • 18 × 22.52",(0,0,-.55),(18,22.52,1.1),pcb,.42)
for side in [-1,1]:
    for n in range(9):
        x,y=side*7.85,(n-4)*2.54
        part("Pad",(x,y,.03),(1.85,1.85,.09),gold,.03,True)
        part("Bore",(x,y,.09),(1.11,1.11,.07),shadow,.02,True)
        part("Plating",(side*8.94,y,-.55),(.16,1.33,1.04),gold,.04)
        stroke([(side*7,y,.025),(side*6.45,y,.025),(side*5,y*.7,.025),(0,y*.7,.025)],tin,.027)
    for n in range(14):
        for a,b in [(side*3.63,(n-6.5)*.46),((n-6.5)*.46,side*3.63)]:
            part("QFN lead",(a,b+1,.16),(.27,.27,.25),tin,.03)
    for n in range(7):
        y=n*1.35-3.85
        part("MLCC",(side*5.45,y,.30),(1.32,.68,.5),tin)
        part("Cap",(side*5.45,y,.35),(.78,.7,.54),chip if n%2 else gold)
    part("Switch",(side*5.55,-6.05,.51),(2.65,2.13,.97),tin,.24)
    part("Key",(side*5.55,-6.05,1.12),(1.65,1.65,.62),chip,.17,True)
    label("RST" if side<0 else "BOOT",side*5.55,-7.72,.1,.56)
part("ESP32-S3",(0,1,.57),(7.12,7.12,1),chip,.18)
label("ESP32-S3",0,1.55,1.09,1.12)
label("SUPERMINI",0,.43,1.09,.51,tin)
part("Index",(-2.87,-1.78,1.1),(.38,.38,.04),ink,.01,True)
part("Crystal",(0,6,.45),(4.5,1.85,.86),tin,.28)
label("40.000",0,6,.89,.53,chip)
part("Ceramic antenna",(0,9.12,.6),(9.6,2.45,1.25),gold,.18)
part("Ceramic",(0,9.12,.66),(7.7,2.48,1.3),ink,.19)
for i in [-1,1]:
    part("LED",(i*5.42,6.42,.51),(1.68,1.68,1),ink,.2)
    part("Diode",(i*5.42,6.42,1.04),(1.15,1.15,.12),lime if i==1 else mint,.05,True)
label("P U L T   /   6",0,-4,.09,.91,mint)
part("USB Type C",(0,-9.6,1.36),(8.88,6.12,2.77),tin,.67)
part("Recess",(0,-12.63,1.35),(7.97,.28,1.98),shadow,.13)
part("Tongue",(0,-12.84,1.35),(6.86,.44,.49),pcb,.13)
for i in range(12):
    part("Contact",((i-5.5)*.51,-13.07,1.37),(.25,.06,.24),gold,.02)
for x in [-2.9,2.9]:
    part("Latch",(x,-10.26,2.76),(1.12,1.66,.08),chip,.04)
for x in [-5.7,5.7]:
    label("S3",x,-9.5,.1,.85)
bpy.ops.wm.save_as_mainfile(filepath=str(out/"Pult-SuperMini.blend"),compress=True)
render("board",1100,1000)

# Six sculpted glyphs on a single orthographic atlas.
for ob in list(s.objects):
    if ob.type not in ("LIGHT","CAMERA"):
        ob.hide_render=True
camera((0,0,45),48)
for i,name in enumerate(("pult","mouse","game","folder","upload","download")):
    x=(i%3-1)*16
    y=8 if i<3 else -8
    def box(a,b,w,h,m,z=0,r=.65):
        return part(name,(x+a,y+b,z),(w,h,1.6),m,r)
    def dot(a,b,d,m,z=1):
        return part(name,(x+a,y+b,z),(d,d,1.45),m,.31,True)
    if i==0:
        box(-3,0,3.8,11,mint)
        box(.3,2.65,8.5,5.7,mint)
        dot(3,2.65,5.7,mint,0)
        dot(2.4,2.65,2.2,pcb)
        dot(2.65,-3.3,3.95,violet,.3)
    elif i==1:
        box(0,0,7.7,10.6,mint,r=.8)
        box(0,2.5,1.2,3,pcb,1)
        dot(0,-2.8,1.3,ink)
    elif i==2:
        box(0,.35,11,6.9,violet)
        for a in [-4,4]:dot(a,-2.4,4.2,violet,0)
        box(-2.8,.7,3.3,1.05,ink,1)
        box(-2.8,.7,1.05,3.3,ink,1)
        dot(2.15,0,1.55,mint)
        dot(3.75,1.7,1.55,lime)
    elif i==3:
        box(-2.7,3,5.4,3.35,mint)
        box(0,-.7,11,7.4,mint,1)
        box(2,-1.7,3,.77,pcb,2)
    else:
        k=1 if i==4 else -1
        stroke([(x-3.6,y+.8*k,0),(x,y+4.4*k,0),(x+3.6,y+.8*k,0)],mint,.93)
        box(0,0,1.85,8.25,mint)
        box(0,-5.37,10,1.52,violet)
render("icons",768,512)
