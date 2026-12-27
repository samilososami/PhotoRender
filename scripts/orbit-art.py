"""Reproduce the original illustrative parametric orbit plate at high density."""
import math
from PIL import Image,ImageDraw,ImageFont
from pathlib import Path
w,h=1312,712
im=Image.new("RGB",(w,h),(23,29,28)); d=ImageDraw.Draw(im)
s=h/190; cx=w*.5;cy=h*.5;unit=min(w*.245,h*.458)
def circle(x,y,r,fill): d.ellipse((x-r,y-r,x+r,y+r),fill=fill)
step=max(18,round(20*s))
for x in range(step//2,w,step):
 for y in range(step//2,h,step):circle(x,y,.58*s,(48,58,51))
# Rotated dashed orbit.
def rotate(x,y):
 th=-6*math.pi/180;dx=x-cx;dy=y-cy
 return (cx+dx*math.cos(th)-dy*math.sin(th),cy+dx*math.sin(th)+dy*math.cos(th))
for i in range(0,360,4):
 t1=i*math.pi/180;t2=(i+1.6)*math.pi/180
 pp=[rotate(cx+unit*.025+unit*1.625*math.cos(t),cy+unit*.49+unit*.20*math.sin(t)) for t in (t1,t2)]
 d.line(pp,fill=(65,82,66),width=max(1,round(s*.65)))
def curve(t):
 r=.97+.37*math.cos(3*t)
 return (r*math.cos(2*t),.59*math.sin(3*t),r*math.sin(2*t))
def transform(x,y,z):
 r=-.36;sn=math.sin(r);co=math.cos(r);a=co*x+sn*z;b=-sn*x+co*z;p=.29
 return (a*.98-y*.10,(y*.995+a*.10)*math.cos(p)-b*math.sin(p),b*math.cos(p)+y*math.sin(p))
dots=[]
for i in range(216):
 t=2*math.pi*i/216;pos=curve(t);ahead=curve(t+.0001)
 tx,ty,tz=(ahead[j]-pos[j] for j in range(3));l=math.sqrt(tx*tx+ty*ty+tz*tz);tx/=l;ty/=l;tz/=l
 ux,uz=-tz,tx;l=math.hypot(ux,uz);ux/=l;uz/=l
 vx,vy,vz=ty*uz,tz*ux-tx*uz,-ty*ux
 for j in range(46):
  v=2*math.pi*(j+.21*math.sin(t*7))/46;cv=math.cos(v);sv=math.sin(v)
  nx,ny,nz=ux*cv+vx*sv,vy*sv,uz*cv+vz*sv
  n=transform(nx,ny,nz)
  if n[2]<-.04:continue
  radius=.235+.024*math.cos(5*v+3*t)
  q=transform(pos[0]+radius*nx,pos[1]+radius*ny,pos[2]+radius*nz)
  depth=(q[2]+1.6)/3.2;lighting=max(0,-.40*n[0]+.77*n[1]+.51*n[2])
  k=max(.08,min(1,.12+.68*lighting+.20*depth))
  k=min(1,k*(1.13 if i%7==0 else 1)*(1.04 if j%6==0 else .99))
  dots.append((q[2],cx+q[0]*unit,cy-q[1]*unit,(.58+.68*k)*(unit/69),(int(51+183*k),int(72+180*k),int(38+116*k))))
for _,x,y,r,col in sorted(dots):circle(x,y,r,col)
m=12*s
for x in [m,w-m]:
 for y in [m,h-m]:
  d.line((x-3*s,y,x+3*s,y),fill=(137,153,140),width=2)
  d.line((x,y-3*s,x,y+3*s),fill=(137,153,140),width=2)
font=ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf",round(8*s))
d.text((m+8*s,18*s-8*s),"FIG. 01",fill=(172,183,172),font=font)
word="ORBIT STUDY";d.text((w-m-8*s-d.textlength(word,font=font),h-18*s),word,fill=(172,183,172),font=font)
ax=m+13*s;ay=h-m-10*s
for xx,yy in ((ax,ay-13*s),(ax+11*s,ay+4*s),(ax-9*s,ay+6*s)):
 d.line((ax,ay,xx,yy),fill=(123,142,121),width=3)
out=Path(__file__).resolve().parents[1]/"app/src/main/assets/ui/orbit-plate.webp"
im.save(out,quality=95,method=6)
print(out)
