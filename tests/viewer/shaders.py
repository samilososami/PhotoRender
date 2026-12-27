"""Extract the actual Android shaders, including formatter-split string literals."""
import re, json, pathlib, sys
p=pathlib.Path("app/src/main/java/com/samilososami/photorender/ViewerSurface.java").read_text()
literal=r'"(?:[^"\\]|\\.)*"'
for name in ("VS","FS"):
    match=re.search(r'String\s+'+name+r'\s*=\s*('+literal+r'(?:\s*\+\s*'+literal+r')*)\s*;',p); assert match,name
    pathlib.Path(sys.argv[1],name).write_text(''.join(json.loads(part) for part in re.findall(literal,match.group(1))))
