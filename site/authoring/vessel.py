"""Generate the original synthetic ceramic study. Run with Blender 5 (see README)."""
import bpy, math, sys, os, numpy as np
from mathutils import Vector
from math import sin,cos,pi
from pathlib import Path
out=Path(os.environ.get("PR_ART_DIR","/tmp/photorender-art"));out.mkdir(parents=True,exist_ok=True)
bpy.ops.object.select_all(action="SELECT"); bpy.ops.object.delete(use_global=False)
scene=bpy.context.scene
# Ceramic profile, including return down the inside of the neck.
profile=[(0.04,.46),(.07,.55),(.12,.57),(.16,.53),(.20,.45),(.28,.44),(.38,.51),(.50,.66),(.69,.85),(.91,1.00),(1.15,1.085),(1.39,1.1),(1.61,1.067),(1.80,.99),(1.98,.85),(2.12,.68),(2.23,.51),(2.32,.40),(2.41,.365),(2.53,.355),(2.66,.35),(2.74,.363),(2.78,.41),(2.81,.46),(2.86,.47),(2.92,.43),(2.935,.37),(2.90,.34),(2.83,.325),(2.73,.32),(2.45,.32),(2.30,.355),(2.21,.43),(2.10,.60),(1.90,.77),(1.60,.91),(1.20,.95),(.80,.72),(.50,.48),(.26,.26)]
def cat(t,a,b,c,d):
 return .5*((2*b)+(-a+c)*t+(2*a-5*b+4*c-d)*t*t+(-a+3*b-3*c+d)*t*t*t)
def smooth_path(P,n):
 P=np.array(P);out=[]
 for j in range(len(P)-1):
  a,b,c,d=[P[min(max(i,0),len(P)-1)] for i in [j-1,j,j+1,j+2]]
  for k in range(n):out.append(cat(k/n,a,b,c,d))
 return out+[P[-1]]
verts=[];polys=[]
def rings(R):
 off=len(verts); N=len(R[0]); verts.extend(v for ring in R for v in ring)
 for i in range(len(R)-1):
  for j in range(N):polys.append((off+i*N+j,off+i*N+(j+1)%N,off+(i+1)*N+(j+1)%N,off+(i+1)*N+j))
R=[]
for z,r in smooth_path(profile,3):
 rr=[]
 for j in range(168):
  a=2*pi*j/168
  # Twelve deeply fluted ribs, thinning towards the foot. A slight lean from hand turning.
  w=max(0,min(1,(z-.27)/.32,(2.25-z)/.48));w=w*w*(3-2*w)
  radial=r*(1+0.048*w*cos(18*a-.46*z)+.011*sin(3*a+1.25*z)+.004*cos(7*a-z))
  rr.append((radial*cos(a)+.045*sin(z*1.35),radial*sin(a),z+.009*sin(2*a+.5*z)))
 R.append(rr)
rings(R)
# Two tapering strap handles. Opposite contour asymmetry keeps the piece tactile.
for sign in [1,-1]:
 points=[(.72,1.89),(.90,1.99),(1.055,2.14),(1.13,2.36),(1.105,2.57),(.99,2.715),(.79,2.77),(.605,2.72),(.46,2.65),(.335,2.67)]
 P=smooth_path(points,6);R=[]
 for k,(x,z) in enumerate(P):
  dx,dz=np.array(P[min(len(P)-1,k+1)])-P[max(0,k-1)]
  D=math.hypot(dx,dz);norm=np.array([-dz/D,dx/D]);rr=[]
  for j in range(16):
   a=2*pi*j/16
   # Two rounded crests and a subtle channel at the top of each strap.
   h=.073*cos(a)*(1+.12*cos(3*a));y=.128*sin(a)
   rr.append((sign*(x+h*norm[0]),y+.025*sign,z+h*norm[1]))
  R.append(rr if sign<0 else rr[::-1])
 rings(R)
mesh=bpy.data.meshes.new("Turned clay");mesh.from_pydata(verts,[],polys);mesh.update()
obj=bpy.data.objects.new("Fluted earthenware",mesh);scene.collection.objects.link(obj)
for p in mesh.polygons:p.use_smooth=True
# Procedural stoneware: mineral flecks, firing variation and fine wheel marks.
mat=bpy.data.materials.new("Iron-rich fired earth");mat.use_nodes=True;nt=mat.node_tree;P=nt.nodes.get("Principled BSDF")
P.inputs["Roughness"].default_value=.82
def node(typ):return nt.nodes.new(typ)
def link(a,k,b,l):nt.links.new(a.outputs[k],b.inputs[l])
tex=node('ShaderNodeTexCoord')
coarse=node('ShaderNodeTexNoise');coarse.inputs['Scale'].default_value=2.8;coarse.inputs['Detail'].default_value=6;coarse.inputs['Roughness'].default_value=.7;link(tex,'Object',coarse,'Vector')
fine=node('ShaderNodeTexNoise');fine.inputs['Scale'].default_value=140;fine.inputs['Detail'].default_value=2.5;link(tex,'Object',fine,'Vector')
mix=node('ShaderNodeMixRGB');mix.blend_type='MULTIPLY';mix.inputs[0].default_value=.4;link(coarse,'Fac',mix,1);link(fine,'Fac',mix,2)
ramp=node('ShaderNodeValToRGB');link(mix,0,ramp,0)
r=ramp.color_ramp;r.elements[0].position=.16;r.elements[0].color=(.092,.029,.012,1); r.elements[1].position=.72;r.elements[1].color=(.62,.31,.17,1)
mid=r.elements.new(.42);mid.color=(.38,.13,.057,1)
link(ramp,0,P,'Base Color')
wave=node('ShaderNodeTexWave');wave.wave_type='BANDS';wave.bands_direction='Z';wave.inputs['Scale'].default_value=51;wave.inputs['Distortion'].default_value=.72;link(tex,'Object',wave,'Vector')
bumpA=node('ShaderNodeBump');bumpA.inputs['Strength'].default_value=.28;bumpA.inputs['Distance'].default_value=.0017;link(wave,'Fac',bumpA,'Height')
bump=node('ShaderNodeBump');bump.inputs['Strength'].default_value=.44;bump.inputs['Distance'].default_value=.0035;link(fine,'Fac',bump,'Height');link(bumpA,'Normal',bump,'Normal'); link(bump,'Normal',P,'Normal')
mesh.materials.append(mat)
def point(ob,pos):
 ob.rotation_euler=(Vector(pos)-ob.location).to_track_quat('-Z','Y').to_euler()
bpy.ops.object.camera_add(location=(4.3,-9.2,5.00));cam=bpy.context.object;point(cam,(0,0,1.45));cam.data.type='ORTHO';cam.data.ortho_scale=3.58;scene.camera=cam
for name,loc,sz,power,col in [('Softbox',(-3.2,-4.2,5.8),3.0,720,(1,.86,.75)),('Bounce',(3.6,-1.2,3.8),4.4,270,(.69,.75,.77)),('Edge',(1.0,3.7,4.6),2.6,680,(1,.71,.50))]:
 bpy.ops.object.light_add(type='AREA',location=loc);l=bpy.context.object;l.name=name;l.data.shape='DISK';l.data.size=sz;l.data.energy=power;l.data.color=col;point(l,(0,0,1.4))
scene.world.color=(.25,.25,.25)
scene.render.engine='CYCLES';scene.cycles.samples=10;scene.cycles.use_denoising=True
N=900;scene.render.resolution_x=N;scene.render.resolution_y=N;scene.render.resolution_percentage=100
scene.render.film_transparent=True;scene.render.image_settings.file_format='PNG';scene.render.image_settings.color_mode='RGBA';scene.render.filepath=str(out/'vessel.png')
# Save true projected geometry for the aligned points and mesh plates.
bpy.context.view_layer.update(); V=np.array(verts); M=np.array(cam.matrix_world.inverted());VV=np.column_stack([V,np.ones(len(V))])@M.T
np.savez_compressed(out/'geometry.npz',p=np.c_[(VV[:,0]/cam.data.ortho_scale+.5)*N,(.5-VV[:,1]/cam.data.ortho_scale)*N,-VV[:,2]],quads=np.asarray(polys),size=N)
bpy.ops.render.render(write_still=True)
