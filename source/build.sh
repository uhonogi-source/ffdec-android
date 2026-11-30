#!/bin/sh
set -eu
SDK=/data/data/com.termux/files/home/android-sdk
OUT=.local-chat-attachments/a9507574-98c9-48f4-8641-78497a480702/outputs/be552b4c-82c2-4f99-87c3-4938cb33043e
CORE=build/android-core/ffdec-core-android-stage2.jar
mkdir -p build/classes build/dex "$OUT"
/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk/bin/javac -g -encoding UTF-8 -source 8 -target 8 -bootclasspath "$SDK/platforms/android-35/android.jar" -classpath "$CORE" -d build/classes src/dev/flashpocket/*.java
jar cf build/classes.jar -C build/classes .
java -cp "$SDK/build-tools/34.0.0/lib/d8.jar" com.android.tools.r8.D8 --lib "$SDK/platforms/android-35/android.jar" --lib "$SDK/platforms/android-35/core-for-system-modules.jar" --min-api 26 --output build/dex build/classes.jar
cp build/android-dex/classes.dex build/dex/classes2.dex
aapt2 link -I "$SDK/platforms/android-35/android.jar" --manifest AndroidManifest.xml -o build/unsigned.apk
(cd build/dex && for f in classes*.dex; do zip -q ../unsigned.apk "$f"; done)
mkdir -p build/apk-meta/META-INF
cp upstream/source/jpexs-decompiler-version26.6.0/libsrc/ffdec_lib/license.txt build/apk-meta/META-INF/FFDec-LICENSE.txt
cp android-port/STAGE2-STATUS.md build/apk-meta/META-INF/FFDec-ANDROID-PORT-NOTICE.txt
(cd build/apk-meta && zip -q ../unsigned.apk META-INF/FFDec-LICENSE.txt META-INF/FFDec-ANDROID-PORT-NOTICE.txt)
if [ ! -f build/testing.p12 ]; then keytool -genkeypair -keystore build/testing.p12 -storepass android -keypass android -alias testing -dname 'CN=Flash Pocket Test' -keyalg RSA -keysize 2048 -validity 3650 >/dev/null 2>&1; fi
java -jar "$SDK/build-tools/34.0.0/lib/apksigner.jar" sign --ks build/testing.p12 --ks-pass pass:android --v4-signing-enabled false --out "$OUT/FlashPocket-0.6.apk" build/unsigned.apk
java -jar "$SDK/build-tools/34.0.0/lib/apksigner.jar" verify "$OUT/FlashPocket-0.6.apk"
cp README.md "$OUT/README.md"
cp android-port/PORT-STATUS.txt "$OUT/PORT-STATUS.txt"
zip -q "$OUT/FlashPocket-source.zip" AndroidManifest.xml src/dev/flashpocket/*.java build.sh README.md android-port/prepare.py android-port/STAGE2-STATUS.md android-port/AS3-PORT-STATUS.md android-port/PORT-STATUS.txt upstream/source/jpexs-decompiler-version26.6.0/libsrc/ffdec_lib/license.txt build/android-core/ffdec-core-android-stage2.jar build/android-dex/classes.dex
