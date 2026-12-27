"""Run in Blender, not system Python. Imports the exact generated files, without conversion."""
import bpy,sys,pathlib
from mathutils import Vector
src=pathlib.Path(sys.argv[sys.argv.index('--')+1])
for ext in ('glb','ply'):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    file=str(src/('fixture.'+ext))
    if ext=='glb': assert bpy.ops.import_scene.gltf(filepath=file)=={'FINISHED'}
    else: assert bpy.ops.wm.ply_import(filepath=file)=={'FINISHED'}
    item=next(o for o in bpy.context.scene.objects if o.type=='MESH')
    mesh=item.data
    assert len(mesh.vertices)==4 and len(mesh.polygons)==4
    assert len(mesh.color_attributes)>0,ext+': missing RGB attribute'
    attr=mesh.color_attributes[0]; palette=[tuple(round(c*255) for c in value.color_srgb[:3]) for value in attr.data]
    assert set(palette)=={(255,0,0),(0,255,0),(0,0,255),(192,127,64)},palette
    # Distance invariant across the one unavoidable glTF Y-up -> Blender Z-up change.
    verts=[item.matrix_world @ v.co for v in mesh.vertices]
    distances=sorted(round((a-b).length,4) for i,a in enumerate(verts) for b in verts[:i])
    expected=[Vector(p) for p in [(-1,0,0),(2,0,0),(0,0,3),(0,1.5,0)]]
    assert distances==sorted(round((a-b).length,4) for i,a in enumerate(expected) for b in expected[:i]),distances
    print('PASS Blender import',ext,mesh.name,attr.name,attr.domain,palette)

for ext in ('glb','ply'):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    file=str(src/('trimmed.'+ext))
    if ext=='glb': assert bpy.ops.import_scene.gltf(filepath=file)=={'FINISHED'}
    else: assert bpy.ops.wm.ply_import(filepath=file)=={'FINISHED'}
    item=next(o for o in bpy.context.scene.objects if o.type=='MESH')
    mesh=item.data
    assert len(mesh.vertices)==3 and len(mesh.polygons)==1
    attr=mesh.color_attributes[0]
    palette=[tuple(round(c*255) for c in value.color_srgb[:3]) for value in attr.data]
    assert set(palette)=={(255,0,0),(0,255,0),(192,127,64)},palette
    # Open boundary retained; no additional geometry.
    assert len(mesh.edges)==3
    print('PASS Blender trimmed import',ext,len(mesh.vertices),len(mesh.polygons),palette)
