#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
cd "$ROOT"
SDK=/data/data/com.termux/files/home/android-sdk
JDK=/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk
OUT=.local-chat-attachments/a9507574-98c9-48f4-8641-78497a480702/outputs/5e40d9b4-8ae5-4f67-bd0d-3a8ca7e3b2ec
CORE=build/android-core/ffdec-core-android-stage2.jar
mkdir -p build/classes build/dex build/native/arm64-v8a "$OUT"
python android-port/package-desktop.py
"$JDK/bin/javac" -g -encoding UTF-8 -source 8 -target 8 -bootclasspath "$SDK/platforms/android-35/android.jar" -classpath "$CORE" -d build/classes src/dev/flashpocket/*.java android-port/desktop/src/dev/flashpocket/desktop/DesktopVM.java android-port/desktop/src/dev/flashpocket/desktop/DesktopNative.java android-port/desktop/src/dev/flashpocket/desktop/DesktopCallbacks.java android-port/desktop/src/dev/flashpocket/desktop/DesktopView.java
jar cf build/classes.jar -C build/classes .
java -cp "$SDK/build-tools/34.0.0/lib/d8.jar" com.android.tools.r8.D8 --lib "$SDK/platforms/android-35/android.jar" --lib "$SDK/platforms/android-35/core-for-system-modules.jar" --min-api 26 --output build/dex build/classes.jar
cp build/android-dex/classes.dex build/dex/classes2.dex
aapt2 compile --dir res -o build/ffdec-res.zip
aapt2 link build/ffdec-res.zip -I "$SDK/platforms/android-35/android.jar" -A build/desktop-assets --manifest AndroidManifest.xml -o build/unsigned-desktop.apk
(cd build/dex && for f in classes*.dex; do zip -q ../unsigned-desktop.apk "$f"; done)
# Android expects native libraries at lib/<ABI>/, not under the build output directory.
mkdir -p build/apk-native/lib/arm64-v8a
cp build/desktop-native/arm64-v8a/*.so build/apk-native/lib/arm64-v8a/
(cd build/apk-native && zip -qr ../unsigned-desktop.apk lib)
mkdir -p build/apk-meta/META-INF
cp upstream/source/jpexs-decompiler-version26.6.0/libsrc/ffdec_lib/license.txt build/apk-meta/META-INF/FFDec-LICENSE.txt
cp android-port/STAGE2-STATUS.md build/apk-meta/META-INF/FFDec-ANDROID-PORT-NOTICE.txt
cp upstream/PojavLauncher/LICENSE build/apk-meta/META-INF/POJAV-LICENSE.txt
cp build/runtime-discovery/openjdk/LICENSE build/apk-meta/META-INF/OPENJDK-LICENSE.txt
cp build/runtime-discovery/openjdk/ADDITIONAL_LICENSE_INFO build/apk-meta/META-INF/OPENJDK-ADDITIONAL-LICENSE.txt
cp build/runtime-discovery/openjdk/ASSEMBLY_EXCEPTION build/apk-meta/META-INF/OPENJDK-ASSEMBLY-EXCEPTION.txt
(cd build/apk-meta && zip -q ../unsigned-desktop.apk META-INF/FFDec-LICENSE.txt META-INF/FFDec-ANDROID-PORT-NOTICE.txt META-INF/POJAV-LICENSE.txt META-INF/OPENJDK-LICENSE.txt META-INF/OPENJDK-ADDITIONAL-LICENSE.txt META-INF/OPENJDK-ASSEMBLY-EXCEPTION.txt)
if [ ! -f build/testing.p12 ]; then "$JDK/bin/keytool" -genkeypair -keystore build/testing.p12 -storepass android -keypass android -alias testing -dname 'CN=Flash Pocket Test' -keyalg RSA -keysize 2048 -validity 3650 >/dev/null 2>&1; fi
"$JDK/bin/java" -jar "$SDK/build-tools/34.0.0/lib/apksigner.jar" sign --ks build/testing.p12 --ks-pass pass:android --v4-signing-enabled false --out "$OUT/FlashPocket-0.7.27.apk" build/unsigned-desktop.apk
"$JDK/bin/java" -jar "$SDK/build-tools/34.0.0/lib/apksigner.jar" verify --verbose "$OUT/FlashPocket-0.7.27.apk"
