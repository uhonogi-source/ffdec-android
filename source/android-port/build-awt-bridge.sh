#!/bin/sh
set -eu
JAVA_INCLUDE=/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk/include
mkdir -p build/native-probe
clang -shared -fPIC -Wall -I"$JAVA_INCLUDE" -I"$JAVA_INCLUDE/linux" upstream/PojavLauncher/app_pojavlauncher/src/main/jni/awt_bridge.c -o build/native-probe/libpojavexec_awt.so
readelf -h build/native-probe/libpojavexec_awt.so
