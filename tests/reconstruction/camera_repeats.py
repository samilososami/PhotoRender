#!/usr/bin/env python3
"""Controlled RGB-only registration fixtures: distinct captures vs repeated camera centres.
Run unique_object.py first. These synthetic JPEGs contain no pose, depth or known intrinsics.
Re-encoding makes repeated viewpoints byte-distinct, like multiple real shutter presses.
"""
import argparse
import json
import shutil
from pathlib import Path
from PIL import Image, ImageEnhance


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--source', type=Path, default=Path(__file__).resolve().parents[1] / 'qa' / 'painted-vase-photos')
    p.add_argument('--out', type=Path, default=Path(__file__).resolve().parents[1] / 'qa')
    p.add_argument('--scenario', action='append', help='Generate only the named scenario (repeatable).')
    args = p.parse_args()
    scenarios = {
        'two-centres-three': [0, 1, 0],
        'two-centres-roll': [0, 1, 0],
        'two-centres-twelve': [0, 1] * 6,
        'one-centre-three': [0, 0, 0],
        'three-centres-three': [0, 1, 2],
        'three-centres-twelve': [0, 1, 2] * 4,
        'three-centres-twenty': ([0, 1, 2] * 7)[:20],
    }
    if args.scenario:
        scenarios = {name: scenarios[name] for name in args.scenario}
    for name in scenarios:
        dst = args.out / ('sfm-' + name)
        if dst.exists():
            raise SystemExit(f'Refusing to overwrite {dst}')
    for name, ids in scenarios.items():
        dst = args.out / ('sfm-' + name)
        frames = dst / 'frames'
        frames.mkdir(parents=True)
        for i, index in enumerate(ids):
            src = args.source / 'frames' / f'{index:05}.jpg'
            out = frames / f'{i:05}.jpg'
            with Image.open(src) as source:
                width, height = source.size
                if i < 2 or name == 'three-centres-three':
                    shutil.copyfile(src, out)
                else:
                    im = source.convert('RGB')
                    if name == 'two-centres-roll':
                        im = im.rotate(2., resample=Image.Resampling.BICUBIC)
                    im = ImageEnhance.Brightness(im).enhance(1 + i * .001)
                    im.save(out, quality=84+i%12, subsampling=0)
            out.with_suffix('.json').write_text(json.dumps({'width':width,'height':height})+'\n')
        (dst/'project.json').write_text(json.dumps({'name':'Synthetic RGB camera-centre control: '+name,'mode':'object','created':1704067200000,'status':'draft','quality':'balanced','synthetic':True,'reconstructionSource':'photos'},indent=2)+'\n')
        print(f'{dst.name}: {len(ids)} JPEGs, {len(set(ids))} source camera centres')

if __name__ == '__main__':
    main()
