#!/usr/bin/env python3
"""Build a separate Android-oriented FFDec tree without modifying upstream."""
from pathlib import Path
import shutil, subprocess, json
root = Path(__file__).resolve().parent.parent
up = root / 'upstream/source/jpexs-decompiler-version26.6.0/libsrc/ffdec_lib'
stage = root / 'build/android-core'
stage.mkdir(parents=True, exist_ok=True)
shutil.copytree(up / 'src', stage / 'src', dirs_exist_ok=True)
# Keep reusable rasterization/configuration code, but remove desktop-only demo UI.
aa = stage / 'src/com/jpexs/decompiler/flash/exporters/shape/aa/AntialiasTools.java'
s = aa.read_text()
demo = s.index('    public static void main(String[] args) {')
s = s[:demo] + '}\n'
for line in (
        'import java.awt.AlphaComposite;\n',
        'import java.awt.Graphics;\n',
        'import java.awt.LinearGradientPaint;\n',
        'import java.awt.MultipleGradientPaint;\n',
        'import java.io.File;\n',
        'import java.io.IOException;\n',
        'import java.util.logging.Level;\n',
        'import java.util.logging.Logger;\n',
        'import javax.imageio.ImageIO;\n',
        'import javax.swing.JFrame;\n',
        'import javax.swing.JPanel;\n'):
    s = s.replace(line, '')
aa.write_text(s)
(stage / 'src/com/jpexs/decompiler/flash/xfl/shapefixer/PathConverterApp.java').unlink()
legacy = stage / 'src/com/jpexs/decompiler/flash/configuration/LegacyConfigurationStorage.java'
s = legacy.read_text().replace('import javax.swing.JOptionPane;\n', '')
s = s.replace('            JOptionPane.showMessageDialog(null, "Cannot save configuration.", "Error", JOptionPane.ERROR_MESSAGE);',
              '            Logger.getLogger(Configuration.class.getName()).severe("Cannot save configuration.");')
legacy.write_text(s)
p = stage / 'src/com/jpexs/decompiler/flash/helpers/SWFDecompilerPlugin.java'
s = p.read_text()
start = s.index('    /**\n     * Get plugins directory.')
end = s.index('    /**\n     * Fire plugin method proxyFileCatched.')
s = s[:start] + '''    /** Android has no JVM source compiler or JVM class-file plugin loader. */
    public static File getPluginsDir() { return null; }

    /** Automatic desktop plugin discovery is disabled on Android. */
    public static void loadPlugins() { }

    /** Explicit loading fails visibly instead of claiming success. */
    public static void loadPlugin(String path) {
        throw new UnsupportedOperationException("Desktop Java plugins are unavailable on Android");
    }

''' + s[end:]
remove = ('javax.tools.', 'com.jpexs.helpers.plugin.', 'com.jpexs.decompiler.flash.configuration.Configuration;', 'com.jpexs.helpers.Helper;', 'com.jpexs.helpers.Path;', 'java.io.IOException;', 'java.lang.reflect.', 'java.net.')
s = '\n'.join(line for line in s.split('\n') if not (line.startswith('import ') and any(x in line for x in remove)))
p.write_text(s)
shutil.rmtree(stage / 'src/com/jpexs/helpers/plugin')
classes = stage / 'classes'
if classes.exists(): shutil.rmtree(classes)
classes.mkdir()
sources = sorted((stage / 'src').rglob('*.java'))
args = stage / 'sources.txt'
args.write_text('\n'.join(str(p) for p in sources))
jars = sorted((up / 'lib').rglob('*.jar'))
cmd = ['javac', '--release', '8', '-encoding', 'UTF-8', '-cp', ':'.join(map(str,jars)), '-d', str(classes), '@'+str(args)]
with (stage / 'compile.log').open('w') as log:
    result = subprocess.run(cmd, stdout=log, stderr=subprocess.STDOUT)
if result.returncode:
    print((stage / 'compile.log').read_text()[-12000:])
    raise SystemExit(result.returncode)
jar = stage / 'ffdec-core-android-stage2.jar'
subprocess.run(['jar','cf',str(jar),'-C',str(classes),'.'],check=True)
report = subprocess.run(['jdeps','--multi-release','base','--ignore-missing-deps','-verbose:class',str(jar)],capture_output=True,text=True,check=True).stdout
(stage / 'dependencies.txt').write_text(report)
compiler = [x for x in report.splitlines() if 'javax.tools.' in x or 'java.compiler' in x]
desktop = [x for x in report.splitlines() if 'java.desktop' in x]
swing = [x for x in report.splitlines() if 'javax.swing.' in x]
assert not compiler, compiler
assert not swing, swing
summary = {'compiled_java_files':len(sources),'java_compiler_references':len(compiler),'java_swing_references':len(swing),'java_desktop_dependency_edges':len(desktop),'android_runtime_verified':False,'apk_integrated':False}
(stage / 'summary.json').write_text(json.dumps(summary,indent=2))
print(json.dumps(summary))
