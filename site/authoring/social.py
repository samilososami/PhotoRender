"""Generate a branded link preview from the same original synthetic plates."""
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
out=Path(__file__).resolve().parents[1]/'assets'; fonts=Path('/tmp')
img=Image.new('RGB',(1200,630),'#141815');D=ImageDraw.Draw(img)
def font(p,n):return ImageFont.truetype(str(p),n)
bar=font(fonts/'pr-Barlow.ttf',131);small=font(fonts/'pr-Manrope.ttf',22);label=font('/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf',15)
D.line((42,83,1158,83),fill='#485344');D.text((42,20),'PhotoRender',font=font(fonts/'pr-Manrope.ttf',35),fill='#edf0e3',stroke_width=0)
D.text((44,134),'ANDROID   /   OFFLINE 3D SCANNING',font=label,fill='#c9f96b')
for text,y in [('MATTER,',160),('MEET MESH',284)]:D.text((39,y),text,font=bar,fill='#eef0e7',stroke_width=0)
w=D.textlength('MEET MESH',font=bar);D.text((41+w,284),'.',font=bar,fill='#c9f96b')
D.text((46,486),'Capture on your phone. Work in Blender.',font=small,fill='#c4cdbd')
source=Image.open(out/'vessel-source.webp').convert('RGBA');points=Image.open(out/'vessel-points.webp').convert('RGBA');mesh=Image.open(out/'vessel-surface.webp').convert('RGBA');P=Image.new('RGBA',source.size);N=source.width
for a,b,src in [(0,.48,source),(.48,.63,points),(.63,1,mesh)]:P.alpha_composite(src.crop((int(a*N),0,int(b*N),N)),(int(a*N),0))
P=P.resize((548,548),Image.Resampling.LANCZOS);img.paste(P,(635,64),P);D.line((42,563,581,563),fill='#485344');D.text((45,580),'FREE APK    /    NO ACCOUNT',font=label,fill='#9fae96');D.text((755,588),'FIG. 01   /   SYNTHETIC FORM STUDY',font=label,fill='#9fae96')
img.save(out/'social.jpg',quality=90,optimize=True)
