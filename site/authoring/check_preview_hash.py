#!/usr/bin/env python3
"""Check that the documented silent preview fingerprint matches the shipped file."""
from pathlib import Path
import hashlib

site = Path(__file__).resolve().parents[1]
preview = site / 'assets' / 'field-study.mp4'
readme = (site / 'README.md').read_text()
size = preview.stat().st_size
sha = hashlib.sha256(preview.read_bytes()).hexdigest()
assert f'({size:,} bytes)' in readme, 'README preview byte count is stale'
assert f'`{sha}`' in readme, 'README preview SHA-256 is stale'
print(f'PASS: exact preview {size:,} bytes, SHA-256 {sha}')
