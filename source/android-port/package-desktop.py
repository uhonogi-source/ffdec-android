#!/usr/bin/env python3
"""Stage Android HotSpot, FFDec and Caciocavallo into APK assets/native libs."""
import os, shutil, tarfile, subprocess, zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
archive = root / 'build/runtime-discovery/jre17-android-arm64.tar.xz'
if not archive.is_file():
    raise SystemExit('Missing verified Android runtime archive: ' + str(archive))
assets = root / 'build/desktop-assets'
native = root / 'build/desktop-native/arm64-v8a'
shutil.rmtree(assets, ignore_errors=True)
shutil.rmtree(native, ignore_errors=True)
(assets / 'runtime').mkdir(parents=True)
(assets / 'desktop').mkdir(parents=True)
native.mkdir(parents=True)

license_dir = root / 'build/runtime-discovery/openjdk'
license_dir.mkdir(parents=True, exist_ok=True)
with tarfile.open(archive, 'r:xz') as license_tar:
    for license_name in ('LICENSE', 'ADDITIONAL_LICENSE_INFO', 'ASSEMBLY_EXCEPTION'):
        member = license_tar.getmember('./legal/java.base/' + license_name)
        stream = license_tar.extractfile(member)
        with stream, (license_dir/license_name).open('wb') as out: shutil.copyfileobj(stream, out)

with tarfile.open(archive, 'r:xz') as tf:
    for member in tf:
        name = member.name.removeprefix('./')
        if not member.isfile() or name.startswith('/') or '..' in Path(name).parts:
            continue
        if name.endswith(('.so', '.dylib')):
            if name.startswith('lib/'):
                source = tf.extractfile(member)
                target = native / Path(name).name
                with source, target.open('wb') as out: shutil.copyfileobj(source, out)
            continue
        include = name == 'release' or name.startswith('conf/') or name.startswith('lib/')
        if not include or name.startswith(('legal/', 'man/', 'include/')):
            continue
        if name.startswith('lib/server/') or name == 'lib/ct.sym':
            continue
        source = tf.extractfile(member)
        target = assets / 'runtime' / name
        target.parent.mkdir(parents=True, exist_ok=True)
        with source, target.open('wb') as out: shutil.copyfileobj(source, out)

payload = root / 'build/desktop-payload'
if not (payload / 'ffdec.jar').is_file():
    raise SystemExit('Missing FFDec desktop payload: run android-port/prepare-desktop.py first')
bootstrap_classes = root / 'build/desktop-bootstrap-classes'
shutil.rmtree(bootstrap_classes, ignore_errors=True)
bootstrap_classes.mkdir(parents=True)
javac = shutil.which('javac')
jar = shutil.which('jar')
if not javac or not jar: raise SystemExit('Host javac and jar are required to build the JVM bootstrap')
subprocess.run([javac, '-source', '8', '-target', '8', '-d', str(bootstrap_classes), str(root/'android-port/desktop/src/dev/flashpocket/desktop/Bootstrap.java'), str(root/'android-port/desktop/src/com/jpexs/decompiler/flash/gui/FileChooser.java')], check=True)
# Keep the Android-specific replacement chooser out of bootstrap.jar.
# If it appears in both classpath JARs, Cacio's loader can pick the unsigned
# copy while the other FFDec classes remain signed, causing a package signer
# mismatch before the GUI is created.
subprocess.run([jar, 'cf', str(payload/'bootstrap.jar'), '-C', str(bootstrap_classes), 'dev/flashpocket/desktop'], check=True)
# Replace the actual FFDec class as well: custom preloaders may bypass classpath overrides.
subprocess.run([jar, 'uf', str(payload/'ffdec.jar'), '-C', str(bootstrap_classes), 'com/jpexs/decompiler/flash/gui/FileChooser.class'], check=True)
# The upstream desktop JAR is signed. After replacing FileChooser.class its
# old digest no longer matches, and HotSpot rejects the whole package with
# "signer information does not match" before FFDec can start. The Android
# payload is already inside the APK's own signed container, so remove the
# upstream JAR signature metadata after this intentional class replacement.
unsigned = payload / 'ffdec.jar.unsigned'
with zipfile.ZipFile(payload/'ffdec.jar', 'r') as source, zipfile.ZipFile(unsigned, 'w', zipfile.ZIP_DEFLATED) as target:
    for info in source.infolist():
        name = info.filename
        upper = name.upper()
        if upper.startswith('META-INF/') and (upper.endswith('.SF') or upper.endswith('.RSA')
                or upper.endswith('.DSA') or upper.endswith('.EC')):
            continue
        target.writestr(info, source.read(name))
unsigned.replace(payload/'ffdec.jar')
with zipfile.ZipFile(payload/'bootstrap.jar') as bootstrap:
    if any(name.startswith('com/jpexs/decompiler/flash/gui/FileChooser') for name in bootstrap.namelist()):
        raise SystemExit('Replacement FileChooser must only be loaded from the patched FFDec JAR')
with zipfile.ZipFile(payload/'ffdec.jar') as ffdec:
    if any(name.upper().startswith('META-INF/') and name.upper().endswith(('.SF', '.RSA', '.DSA', '.EC')) for name in ffdec.namelist()):
        raise SystemExit('FFDec JAR signature blocks were not removed')
# Fail packaging if the compatibility patch is missing from the shipped library.
with zipfile.ZipFile(payload/'lib/substance-6.2.jar') as substance:
    patched = substance.read('org/pushingpixels/substance/internal/ui/SubstanceRootPaneUI.class')
    if b'safeTitlePane' not in patched:
        raise SystemExit('Substance title-pane compatibility patch is missing')
shutil.copytree(payload, assets / 'desktop', dirs_exist_ok=True)

include = Path('/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk/include')
clang = shutil.which('clang')
if not clang: raise SystemExit('clang not found')
commands = [
    [clang, '-shared', '-fPIC', '-Wall', '-Wextra', '-Werror', '-Wno-unused-parameter', f'-I{include}', f'-I{include / "linux"}', str(root/'android-port/desktop/native/vm_launcher.c'), '-ldl', '-o', str(native/'libflashpocket_vm.so')],
    [clang, '-shared', '-fPIC', '-Wall', '-Wextra', '-Werror', '-Wno-unused-parameter', f'-I{include}', f'-I{include / "linux"}', str(root/'android-port/desktop/native/awt_bridge.c'), '-o', str(native/'libflashpocket_awt.so')],
]
# Pojav's Caciocavallo JNI shim supplies AWT entry points without X11.
commands.append([clang, '-shared', '-fPIC', '-Wall', '-Wextra',
    '-Wno-unused-parameter', f'-I{include}', f'-I{include / "linux"}',
    str(root/'upstream/PojavLauncher/app_pojavlauncher/src/main/jni/awt_xawt/xawt_fake.c'),
    '-L' + str(native), '-Wl,--no-as-needed', '-lawt_headless',
    '-o', str(native/'libawt_xawt.so')])
for command in commands: subprocess.run(command, check=True)
if not (native/'libjvm.so').is_file(): raise SystemExit('JRE archive had no libjvm.so')
if not (assets/'runtime/lib/modules').is_file(): raise SystemExit('JRE archive had no Java module image')
print('assets bytes:', sum(p.stat().st_size for p in assets.rglob('*') if p.is_file()))
print('native bytes:', sum(p.stat().st_size for p in native.iterdir() if p.is_file()))
print('runtime libs:', len(list(native.glob('*.so'))))
