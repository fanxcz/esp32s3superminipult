"""Parametric Pult case by fanxcz. Run with Blender 4.3 in background."""
import bpy
import bmesh
import os
from pathlib import Path

OUT = Path(os.environ.get("PULT_OUT", "case-output")).resolve()
OUT.mkdir(parents=True, exist_ok=True)
PCB_X, PCB_Y = 18.0, 22.52
X, Y = PCB_X + 0.8, PCB_Y + 0.8
wall = 1.6
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.unit_settings.system = 'METRIC'
scene.unit_settings.scale_length = 0.001
scene['author'] = 'fanxcz'


def box(name, size, center, bevel=0):
    bpy.ops.mesh.primitive_cube_add(size=1, location=center)
    obj = bpy.context.object
    obj.name = name
    obj.dimensions = size
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    if bevel:
        mod = obj.modifiers.new('Corner radius', 'BEVEL')
        mod.width = bevel
        mod.segments = 5
        bpy.ops.object.modifier_apply(modifier=mod.name)
    return obj


def combine(obj, tool, operation='DIFFERENCE'):
    bpy.context.view_layer.objects.active = obj
    mod = obj.modifiers.new('Shell', 'BOOLEAN')
    mod.operation = operation
    mod.object = tool
    bpy.ops.object.modifier_apply(modifier=mod.name)
    bpy.data.objects.remove(tool, do_unlink=True)


def export(obj, colour):
    bm = bmesh.new()
    bm.from_mesh(obj.data)
    assert all(e.is_manifold for e in bm.edges)
    assert bm.calc_volume() > 0
    print(obj.name, 'mm3', round(bm.calc_volume(), 1))
    bm.free()
    mat = bpy.data.materials.new(obj.name)
    mat.diffuse_color = colour
    obj.data.materials.append(mat)
    bpy.ops.object.select_all(action='DESELECT')
    obj.select_set(True)
    bpy.ops.wm.stl_export(filepath=str(OUT/(obj.name+'.stl')), export_selected_objects=True)


base = box('Pult-base', (X+2*wall, Y+2*wall, 10), (0,0,5), 1.15)
combine(base, box('Pocket', (X,Y,12), (0,0,7.6), 0.5))
combine(base, box('USB', (13,6,12), (0,-Y/2,7.8), 0.5))
for sign in (-1, 1):
    combine(base, box('PCB rail', (1.3,Y-2,1.8), (sign*(X/2-0.55),0,2.25)))
export(base, (0.03,0.12,0.18,1))
lid = box('Pult-lid', (X+2*wall,Y+2*wall,1.8), (0,0,0.9), 0.65)
for sign in (-1,1):
    combine(lid, box('Lip', (1.2,Y-3,2.0), (sign*(X/2-0.85),0,2.55), 0.2),'UNION')
for y in (-6,-3,0,3,6):
    combine(lid, box('Vent', (11,1.35,5), (0,y,1), 0.45))
export(lid, (0.07,0.68,0.52,1))
lid.location.x = X + 9
bpy.ops.wm.save_as_mainfile(filepath=str(OUT/'Pult.blend'))
