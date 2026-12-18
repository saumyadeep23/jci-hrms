"""Prepare the tested class patch against the current UAT JAR; do not modify UAT."""
from pathlib import Path
import hashlib
import json
import os
import shutil
import struct
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[2]
BACKEND = ROOT / 'backend/releases/external-officers-20261218'
FRONTEND = ROOT / 'frontend/releases/external-officers-20261218'
BASELINE = ROOT / 'backend/releases/hrms-backend-leave-log-withdrawal.jar'
FRONTEND_BUILD = ROOT / 'tmp/external-officer-release/frontend-dist'

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest().upper()

def write_json(path, value):
    path.write_text(json.dumps(value, indent=2) + '\n', encoding='utf-8')

def class_info(data):
    """Read JVM symbol references for project-local binary compatibility checks."""
    pos = 8
    def u2():
        nonlocal pos
        value = struct.unpack_from('>H', data, pos)[0]; pos += 2
        return value
    def u4():
        nonlocal pos
        value = struct.unpack_from('>I', data, pos)[0]; pos += 4
        return value
    count = u2(); cp = [None] * count; index = 1
    while index < count:
        tag = data[pos]; pos += 1
        if tag == 1:
            length = u2(); cp[index] = (tag, data[pos:pos+length].decode('utf-8', errors='replace')); pos += length
        elif tag in (7, 8, 16, 19, 20): cp[index] = (tag, u2())
        elif tag in (9, 10, 11, 12, 17, 18): cp[index] = (tag, u2(), u2())
        elif tag in (3, 4): pos += 4
        elif tag in (5, 6): pos += 8; index += 1
        elif tag == 15: cp[index] = (tag, data[pos], struct.unpack_from('>H', data, pos+1)[0]); pos += 3
        else: raise ValueError(f'Unsupported constant-pool tag {tag}')
        index += 1
    def classname(index): return cp[cp[index][1]][1] if index else None
    u2(); name = classname(u2()); superclass = classname(u2())
    parents = ([superclass] if superclass else []) + [classname(u2()) for _ in range(u2())]
    members = set()
    for _kind in range(2):
        for _ in range(u2()):
            u2(); member = cp[u2()][1]; descriptor = cp[u2()][1]
            members.add((member, descriptor))
            for _ in range(u2()): u2(); length = u4(); pos += length
    refs = []
    for item in cp:
        if item and item[0] in (9, 10, 11):
            owner = classname(item[1]); pair = cp[item[2]]
            refs.append((owner, cp[pair[1]][1], cp[pair[2]][1]))
    return name, parents, members, refs

def prepare():
    BACKEND.mkdir(parents=True, exist_ok=True)
    FRONTEND.mkdir(parents=True, exist_ok=True)
    if not BASELINE.is_file() or not (FRONTEND_BUILD / 'index.html').is_file():
        raise SystemExit('Tested baseline JAR or frontend build is missing')
    changed = subprocess.check_output(['git','diff','--name-only'], cwd=ROOT, text=True, stderr=subprocess.DEVNULL).splitlines()
    untracked = subprocess.check_output(['git','ls-files','--others','--exclude-standard'], cwd=ROOT, text=True).splitlines()
    java_sources = sorted({name for name in changed+untracked if name.startswith('backend/src/main/java/') and name.endswith('.java')})
    entries = {}
    for name in java_sources:
        relative = Path(name).relative_to('backend/src/main/java')
        directory = ROOT / 'backend/target/classes' / relative.parent
        files = [directory / (relative.stem+'.class'), *sorted(directory.glob(relative.stem+'$*.class'))]
        for source in files:
            if not source.is_file(): raise SystemExit(f'Missing compiled release class: {source}')
            key = source.relative_to(ROOT / 'backend/target/classes').as_posix()
            entries[key] = source
    migration = Path('db/migration/V295__external_officers_and_reporting_authorities.sql')
    entries[migration.as_posix()] = ROOT / 'backend/src/main/resources' / migration
    for name, source in entries.items():
        target = BACKEND / name; target.parent.mkdir(parents=True, exist_ok=True); shutil.copy2(source, target)
    # The current local leave service contains a separate, undeployed notification refactor.
    # Keep all deployed methods and nested types; inline only this release's external-officer check.
    tools_dir = ROOT / 'tmp/external-officer-release/build-tools'
    lib_dir = tools_dir / 'lib'; lib_dir.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(BASELINE) as archive:
        for item in archive.infolist():
            if item.filename.startswith('BOOT-INF/lib/') and item.filename.endswith('.jar'):
                destination=lib_dir/Path(item.filename).name
                if not destination.exists(): destination.write_bytes(archive.read(item))
        for key in list(entries):
            if key=='in/gov/jci/hrms/service/LeaveApplicationService.class' or key.startswith('in/gov/jci/hrms/service/LeaveApplicationService$'):
                entries.pop(key)
    bytebuddy = Path.home()/'.m2/repository/net/bytebuddy/byte-buddy/1.14.18/byte-buddy-1.14.18.jar'
    if not bytebuddy.is_file(): raise SystemExit('Build-time Byte Buddy library is missing')
    classpath=os.pathsep.join([str(ROOT/'backend/target/classes'),str(lib_dir/'*'),str(bytebuddy),str(tools_dir)])
    helper=ROOT/'deploy/windows/PrepareExternalLeaveGuard.java'
    jdk=Path('C:/Program Files/Java/jdk-21.0.12.1/bin')
    subprocess.run([str(jdk/'javac.exe'),'--release','21','-cp',classpath,'-d',str(tools_dir),str(helper)],check=True,cwd=ROOT,timeout=120)
    leave_key='in/gov/jci/hrms/service/LeaveApplicationService.class'
    subprocess.run([str(jdk/'java.exe'),'-cp',classpath,'PrepareExternalLeaveGuard',str(BASELINE),str(BACKEND/leave_key)],check=True,cwd=ROOT,timeout=120)
    entries[leave_key]=BACKEND/leave_key
    with zipfile.ZipFile(BASELINE) as archive:
        if 'BOOT-INF/classes/db/migration/V294__ipr_annual_returns.sql' not in archive.namelist():
            raise SystemExit('Baseline does not include the deployed IPR V294 release')
        merged = {name[len('BOOT-INF/classes/'):]: archive.read(name) for name in archive.namelist()
                  if name.startswith('BOOT-INF/classes/') and name.endswith('.class')}
    merged.update({key: source.read_bytes() for key, source in entries.items() if key.endswith('.class')})
    info = {key[:-6]: class_info(data) for key, data in merged.items()}
    def available(owner, member, descriptor, visited=None):
        visited = set() if visited is None else visited
        if owner in visited: return False
        visited.add(owner)
        if owner not in info: return not owner.startswith('in/gov/jci/hrms/')
        _, parents, members, _ = info[owner]
        if (member, descriptor) in members: return True
        return any(parent != 'java/lang/Object' and available(parent,member,descriptor,visited.copy()) for parent in parents)
    errors = []
    for key in entries:
        if not key.endswith('.class'): continue
        for owner, member, descriptor in info[key[:-6]][3]:
            if owner.startswith('in/gov/jci/hrms/') and not available(owner,member,descriptor):
                errors.append(f'{key}: unresolved {owner}.{member}{descriptor}')
    if errors: raise SystemExit('\n'.join(errors))
    shutil.copytree(FRONTEND_BUILD, FRONTEND, dirs_exist_ok=True)
    write_json(BACKEND / 'manifest.json', [{'path': key, 'sha256': digest(BACKEND/key)} for key in sorted(entries)])
    write_json(BACKEND / 'frontend-manifest.json', [{'path': path.relative_to(FRONTEND).as_posix(), 'sha256': digest(path)} for path in sorted(FRONTEND.rglob('*')) if path.is_file()])
    write_json(BACKEND / 'baseline.json', {'jar': BASELINE.relative_to(ROOT).as_posix(), 'sha256': digest(BASELINE)})
    write_json(BACKEND / 'source-manifest.json', [{'path': name, 'sha256': digest(ROOT/name)} for name in java_sources])
    tool_names = ['deploy/windows/deploy-external-officers-20261218.ps1','deploy/windows/RunExternalOfficerMigration.java','deploy/windows/PrepareExternalLeaveGuard.java','deploy/windows/prepare-external-officers-20261218.py']
    write_json(BACKEND / 'deployment-tools-manifest.json', [{'path': name, 'sha256': digest(ROOT/name)} for name in tool_names])
    print(f'PREPARED: {len(java_sources)} Java sources, {len(entries)-1} compiled classes, V295 and frontend release')
    print('Project-local class/member compatibility checked against the current UAT JAR; no live changes performed.')

if __name__ == '__main__': prepare()
