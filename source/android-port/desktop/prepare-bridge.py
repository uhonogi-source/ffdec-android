from pathlib import Path
import subprocess
root = Path(__file__).resolve().parents[2]
source = root/'upstream/PojavLauncher/app_pojavlauncher/src/main/jni/awt_bridge.c'
out = root/'android-port/desktop/native/awt_bridge.c'
text = source.read_text().replace('net/kdt/pojavlaunch/MainActivity', 'dev/flashpocket/desktop/DesktopCallbacks').replace('Java_net_kdt_pojavlaunch_AWTInputBridge_nativeSendData', 'Java_dev_flashpocket_desktop_DesktopNative_sendInput').replace('Java_net_kdt_pojavlaunch_utils_JREUtils_renderAWTScreenFrame', 'Java_dev_flashpocket_desktop_DesktopNative_renderFrame').replace('class_MainActivity, "openLink", "(Ljava/lang/String;)V");\n        method_Query', 'class_MainActivity, "openPath", "(Ljava/lang/String;)V");\n        method_Query')
# A frame local reference must not accumulate on the attached HotSpot render thread.
text = text.replace('// (*env)->DeleteLocalRef(env, androidRgbArray);', '(*runtimeJNIEnvPtr_GRAPHICS)->DeleteLocalRef(runtimeJNIEnvPtr_GRAPHICS, jreRgbArray);')
out.write_text('/* Generated from upstream PojavLauncher awt_bridge.c; see upstream license. */\n'+text)
jdk='/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk/include'
subprocess.run(['clang','-shared','-fPIC','-Wall','-Werror=implicit-function-declaration','-I'+jdk,'-I'+jdk+'/linux',str(out),'-o',str(root/'build/native-probe/libflashpocket_awt.so')],check=True)
print('Flash Pocket JNI bridge compiled. Runtime test pending.')
