"""Validate the exported container, topology, color interpretation and padding independently."""
import pathlib,struct,json,sys,math
root=pathlib.Path(sys.argv[1])
for name,face in [('fixture',True),('points',False)]:
    b=(root/(name+'.glb')).read_bytes()
    magic,rev,length=struct.unpack_from('<III',b)
    assert (magic,rev,length)==(0x46546c67,2,len(b))
    length,typ=struct.unpack_from('<II',b,12)
    assert length%4==0 and typ==0x4e4f534a
    j=json.loads(b[20:20+length]); n,t=struct.unpack_from('<II',b,20+length); data=b[28+length:]
    assert n==len(data)==j['buffers'][0]['byteLength'] and t==0x004e4942
    assert j["extras"]["photorenderScale"]==("estimated_metres" if face else "relative_units")
    primitive=j['meshes'][0]['primitives'][0];assert primitive['mode']==(4 if face else 0)
    assert 'KHR_materials_unlit' in j['materials'][0]['extensions']
    views=j['bufferViews']; access=j['accessors']
    for a in access:
        v=views[a['bufferView']];off=v['byteOffset']; size={'VEC3':3,'VEC4':4,'SCALAR':1}[a['type']]*{5126:4,5125:4,5123:2}[a['componentType']]
        assert off%4==0 and v['byteLength']==size*a['count'] and off+v['byteLength']<=len(data)
    assert struct.unpack_from('<12f',data)==(-1,0,0,2,0,0,0,0,3,0,1.5,0)
    assert access[1]['normalized']; color=struct.unpack_from('<16H',data,views[1]['byteOffset'])
    assert color[:12]==(65535,0,0,65535,0,65535,0,65535,0,0,65535,65535)
    rgb=tuple(round(65535*((k/255+.055)/1.055)**2.4) for k in (192,127,64));assert color[12:]==rgb+(65535,)
    if face: assert struct.unpack_from('<12I',data,views[2]['byteOffset'])==(0,1,3,1,2,3,2,0,3,0,2,1)
    else: assert len(views)==2 and 'indices' not in primitive
    print(name+'.glb: valid container, accessor bounds, coordinates, topology and linear colors')
