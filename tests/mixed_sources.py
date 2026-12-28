#!/usr/bin/env python3
"""Build local, reproducible mixed-source tests from the licensed TUM fixture.
No external data redistribution. Run tests/tum_desk.py first.
"""
import argparse
import json
from pathlib import Path
import shutil


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--root', type=Path, default=Path(__file__).parent / 'qa')
    a = p.parse_args()
    root = a.root
    source = root / 'tum-fr1-desk'
    frames = sorted((source / 'frames').glob('*.json'))
    if len(frames) < 20:
        raise SystemExit('Generate the local TUM fixture first')
    for suffix, selection in [('auto','auto'), ('tracked','tracked:pass-a'), ('photos','photos'), ('missing','tracked:missing')]:
        output = root / ('mixed-tum-' + suffix)
        folder = output / 'frames'
        folder.mkdir(parents=True, exist_ok=True)
        project = json.loads((source / 'project.json').read_text())
        project.update(name='Mixed source test: ' + suffix, reconstructionSource=selection)
        (output / 'project.json').write_text(json.dumps(project, indent=2) + '\n')
        for n, f in enumerate(frames):
            info = json.loads(f.read_text())
            jpg = f.with_suffix('.jpg')
            shutil.copyfile(jpg, folder / jpg.name)
            if n < 20:
                info['sessionId'] = 'pass-a'
                info['depthSource'] = 'physical'
                for field in ('depthFile', 'confidenceFile'):
                    if field in info:
                        shutil.copyfile(source / 'frames' / info[field], folder / info[field])
            else:
                for key in ('pose', 'target', 'points', 'depthFile', 'confidenceFile', 'depthWidth', 'depthHeight', 'depthIntrinsics', 'depthSource', 'sessionId'):
                    info.pop(key, None)
            (folder/f.name).write_text(json.dumps(info, indent=2) + '\n')
        print(output, len(frames), selection)

if __name__ == '__main__':
    main()
