#!/usr/bin/env python3
"""Move only the dedicated local PhotoRenderQA virtual-scene camera. Requires grpcio, PyJWT, cryptography.
Uses the two narrowly allowlisted methods from SDK emulator_controller.proto.
Launch the dedicated test AVD with -grpc 8556 -grpc-use-jwt and a QA-specific allowlist.
"""
import argparse
import base64
import configparser
import json
import os
from pathlib import Path
import struct
import subprocess
import time
import grpc
import jwt
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('x',type=float)
parser.add_argument('y',type=float)
parser.add_argument('z',type=float)
parser.add_argument('--seconds',type=float,default=1.)
parser.add_argument('--rotate',action='store_true',help='Relative rotation in radians instead of velocity in m/s')
parser.add_argument('--discovery',type=Path,required=True,help='Exact PhotoRenderQA emulator pid_info.ini file')
a=parser.parse_args()
serial='emulator-5560'
adb='/tools/codex/android-sdk/platform-tools/adb'
assert subprocess.check_output([adb,'-s',serial,'emu','avd','name']).decode().splitlines()[0]=='PhotoRenderQA'
assert 0<a.seconds<=4 and max(abs(a.x),abs(a.y),abs(a.z))<=2

listeners=subprocess.check_output(['ss','-ltn'],text=True).splitlines()
address=[l.split()[3] for l in listeners[1:] if l.split()[3].endswith(':8556')]
assert address and all(s in ('127.0.0.1:8556','[::1]:8556','[::ffff:127.0.0.1]:8556') for s in address), 'No exclusively local RPC server'
config=configparser.ConfigParser(interpolation=None)
config.read_string('[emulator]\n'+a.discovery.read_text())
info=config['emulator']
assert info.get('grpc.port')=='8556'
jwkdir=Path(info['grpc.jwks'])
assert jwkdir.is_dir() and jwkdir.stat().st_uid==os.getuid() and not (jwkdir.stat().st_mode&0o077), 'Not a private QA key directory'
# Each invocation has an ephemeral EC key restricted to the requested virtual-camera method.
key=ec.generate_private_key(ec.SECP256R1())
kid='captureqa-'+os.urandom(8).hex()
n=key.public_key().public_numbers()
b64=lambda i:base64.urlsafe_b64encode(i.to_bytes(32,'big')).decode().rstrip('=')
public=jwkdir/(kid+'.jwk')
jwk={'keys':[{'kty':'EC','crv':'P-256','x':b64(n.x),'y':b64(n.y),'kid':kid,'alg':'ES256','use':'sig'}]}
tmp=public
with open(tmp,'x') as out:out.write(json.dumps(jwk))
tmp.chmod(0o600)
try:
    active=Path(info['grpc.jwk_active'])
    for _ in range(30):
        if active.exists() and kid in active.read_text():break
        time.sleep(.2)
    else: raise RuntimeError('Emulator did not load new scoped public key')
    now=int(time.time())
    base='/android.emulation.control.EmulatorController/'
    method=base+('rotateVirtualSceneCamera' if a.rotate else 'setVirtualSceneCameraVelocity')
    token=jwt.encode({'iss':'photorender-capture-qa','aud':[method],'iat':now-2,'exp':now+60},key,algorithm='ES256',headers={'kid':kid,'typ':None})
    metadata=(('authorization','Bearer '+token),)
    with grpc.insecure_channel('127.0.0.1:8556') as channel:
        call=channel.unary_unary(method)
        def message(x,y,z):return b'\x0d'+struct.pack('<f',x)+b'\x15'+struct.pack('<f',y)+b'\x1d'+struct.pack('<f',z)
        call(message(a.x,a.y,a.z),timeout=4,metadata=metadata)
        if not a.rotate:
            try:time.sleep(a.seconds)
            finally:call(message(0.,0.,0.),timeout=4,metadata=metadata)
finally:
    public.unlink(missing_ok=True)
