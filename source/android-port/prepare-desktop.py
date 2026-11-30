#!/usr/bin/env python3
"""Stage the original FFDec and Cacio; do not claim a JVM is bundled."""
from pathlib import Path
import shutil, subprocess, json, zipfile
root = Path(__file__).resolve().parent.parent
out = root / 'build/desktop-payload'
out.mkdir(parents=True, exist_ok=True)
ffdec = root / 'upstream/deb26.6.0/usr/share/java/ffdec'
for name in ('ffdec.jar', 'lib', 'license.txt'):
    source = ffdec / name
    if source.is_dir(): shutil.copytree(source, out / name, dirs_exist_ok=True)
    elif source.exists(): shutil.copy2(source, out / name)
cacio = root / 'upstream/PojavLauncher/app_pojavlauncher/src/main/assets/components/caciocavallo17'
shutil.copytree(cacio, out / 'cacio', dirs_exist_ok=True)
classes = root / 'build/desktop-bootstrap-classes'
classes.mkdir(exist_ok=True)
jdk = Path('/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk')
subprocess.run([str(jdk/'bin/javac'), '--release', '17', '-d', str(classes), str(root/'android-port/desktop/src/dev/flashpocket/desktop/Bootstrap.java')], check=True)
subprocess.run([str(jdk/'bin/jar'), '--create', '--file', str(out/'bootstrap.jar'), '-C', str(classes), '.'], check=True)
# Keep app-private paths symbolic until the Android installer chooses a directory.
args = ['-Djava.awt.headless=false', '-Dcacio.managed.screensize=1280x720', '-Dcacio.font.fontmanager=sun.awt.X11FontManager', '-Dcacio.font.fontscaler=sun.font.FreetypeFontScaler', '-Dawt.toolkit=com.github.caciocavallosilano.cacio.ctc.CTCToolkit', '-Djava.awt.graphicsenv=com.github.caciocavallosilano.cacio.ctc.CTCGraphicsEnvironment', '-Djava.system.class.loader=com.github.caciocavallosilano.cacio.ctc.CTCPreloadClassLoader']
for package in ['java.desktop/java.awt','java.desktop/java.awt.peer','java.desktop/sun.awt.image','java.desktop/sun.java2d','java.desktop/java.awt.dnd.peer','java.desktop/sun.awt','java.desktop/sun.awt.event','java.desktop/sun.awt.datatransfer','java.desktop/sun.font','java.base/sun.security.action']:
    args.append('--add-exports='+package+'=ALL-UNNAMED')
for package in ['java.base/java.util','java.desktop/java.awt','java.desktop/sun.font','java.desktop/sun.java2d','java.base/java.lang.reflect','java.base/java.net']:
    args.append('--add-opens='+package+'=ALL-UNNAMED')
args += ['-Xbootclasspath/a:' + ':'.join('${PAYLOAD}/cacio/'+p.name for p in sorted((out/'cacio').glob('*.jar'))), '-Dflashpocket.home=${PRIVATE_HOME}', '-cp', '${PAYLOAD}/bootstrap.jar:${PAYLOAD}/ffdec.jar:${PAYLOAD}/lib/*', 'dev.flashpocket.desktop.Bootstrap']
(out/'launch-args.json').write_text(json.dumps(args, indent=2)+'\n')
# Validate the original main entry point without claiming a graphical Android run.
r = subprocess.run([str(jdk/'bin/java'), '-Dflashpocket.home='+str(root/'build/desktop-test-home'), '-cp', str(out/'bootstrap.jar')+':'+str(out/'ffdec.jar')+':'+str(out/'lib/*'), 'dev.flashpocket.desktop.Bootstrap', '-help'], capture_output=True, text=True, timeout=60)
(root/'build/desktop-bootstrap-test.log').write_text(r.stdout+r.stderr)
if r.returncode: raise RuntimeError('Bootstrap test failed: '+r.stderr[-2000:])
report = {'bootstrap_cli_exit':r.returncode, 'ffdec_help_present': 'JPEXS' in r.stdout+r.stderr, 'payload_jars':len(list(out.rglob('*.jar'))), 'android_runtime_bundled':False, 'android_gui_tested':False, 'remaining':['Relocatable Android HotSpot runtime and native dependencies','Adapt Pojav JNI callbacks and render/input bridge','Android activity and private runtime installation','Device GUI and editing tests']}
(root/'build/desktop-stage-status.json').write_text(json.dumps(report, indent=2)+'\n')
print(json.dumps(report, indent=2))
