"""Publish the checked CPF frontend with backup and index-last replacement."""
from datetime import datetime
from pathlib import Path
import hashlib
import json
import shutil
import argparse

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--release', default='cpf-anomalies-20261217')
args = parser.parse_args()
release_parent = (root / 'frontend/releases').resolve()
release = (release_parent / args.release).resolve()
assert release.parent == release_parent, 'Release must be directly inside frontend/releases'
dist = root / 'frontend/dist'
manifest_path = release / 'manifest-sha256.json'

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

manifest = [{'path': p.relative_to(release).as_posix(), 'sha256': digest(p)}
            for p in sorted(release.rglob('*')) if p.is_file() and p != manifest_path]
assert manifest and (release / 'index.html').is_file(), 'Missing frontend release'
manifest_path.write_text(json.dumps(manifest, indent=2), encoding='utf-8')
backup = root / 'backups' / (release.name + '-frontend-' + datetime.now().strftime('%Y%m%d-%H%M%S-%f'))
shutil.copytree(dist, backup / 'frontend-dist')

try:
    for entry in sorted(manifest, key=lambda e: e['path'] == 'index.html'):
        source = release / entry['path']
        target = dist / entry['path']
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, target)
        assert digest(target) == entry['sha256'], f"Published hash mismatch: {entry['path']}"
    assert digest(dist / 'index.html') == digest(release / 'index.html')
except Exception:
    previous = backup / 'frontend-dist'
    for source in sorted(previous.rglob('*'), key=lambda p: p.name == 'index.html'):
        if source.is_file():
            target = dist / source.relative_to(previous)
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, target)
    raise
(backup / 'published-manifest.json').write_text(json.dumps(manifest, indent=2), encoding='utf-8')
print(f'PUBLISHED: {len(manifest)} checked files to {dist}')
print(f'Backup: {backup}')
