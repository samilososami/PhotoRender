"""Generate an honest screen contact sheet. No synthetic native UI.
Run: gallery.py library.png capture.png viewer.png [trim.png] [export.png]
Use a dash for optional missing screenshots; at least library and viewer must be provided.
"""
from pathlib import Path
from PIL import Image
import sys
src=Path(__file__).resolve().parents[1]
specs=[
 ('library','Library','Keep drafts and completed scans together.','The actual Android library screen and new scan action.'),
 ('capture','Capture','Overlap guidance and the previous view. Emulator virtual scene.','The actual guided photo capture screen using the Android emulator’s virtual room, with the last saved view visible.'),
 ('viewer','Inspect','Inspect real reconstructed geometry before export.','The native viewer displaying the reconstructed synthetic sample.'),
 ('trim','Trim','Remove unwanted geometry before export.','The native trim controls with the synthetic reconstruction.'),
 ('export','Export','Choose a Blender-compatible file format.','The actual app’s GLB and PLY export options.'),
]
figs=[]
if len(sys.argv)<4 or sys.argv[1]=='-' or sys.argv[3]=='-':raise SystemExit('Provide the genuine library and viewer screenshots.')
for (slug,name,caption,alt),path in zip(specs,sys.argv[1:]):
 if path=='-':continue
 i=len(figs)+1
 im=Image.open(path).convert('RGB');im.thumbnail((750,1600),Image.Resampling.LANCZOS)
 im.save(src/f'assets/screen-{slug}.webp',quality=93,method=6)
 figs.append(f'<figure><a class="screen-link" href="assets/screen-{slug}.webp" data-title="{name}" data-alt="{alt}" aria-label="Enlarge {name.lower()} screen"><img src="assets/screen-{slug}.webp" alt="{alt}" width="{im.width}" height="{im.height}" loading="lazy"><span aria-hidden="true">↗</span></a><figcaption><span class="micro">0{i} /</span><strong>{name}</strong><p>{caption}</p></figcaption></figure>')
p=src/'index.html';s=p.read_text()
a=s.index('<!--APP-GALLERY-START-->');b=s.index('<!--APP-GALLERY-END-->')
s=s[:a]+'''<!--APP-GALLERY-START--><div class="gallery-block" id="app-gallery"><div class="gallery-details"><div><span class="micro">Android / screen contact sheet</span><h3>On the phone.</h3></div><p>Actual Android emulator screens.<br> The example shown is a synthetic reconstruction.</p></div><div class="gallery-track" aria-label="App screenshots">'''+''.join(figs)+'</div><p class="gallery-hint">Open any frame for a closer look. <span>Swipe to explore →</span></p></div>'+s[b:]
p.write_text(s)
