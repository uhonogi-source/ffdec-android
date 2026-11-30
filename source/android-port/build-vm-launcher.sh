#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
JAVA_INCLUDE=/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk/include
SDK=/data/data/com.termux/files/home/android-sdk
mkdir -p build/desktop-native build/desktop-android-classes
clang -shared -fPIC -Wall -Wextra -Werror -I"$JAVA_INCLUDE" -I"$JAVA_INCLUDE/linux" android-port/desktop/native/vm_launcher.c -ldl -Wl,--disable-new-dtags,-rpath,'$ORIGIN' -o build/desktop-native/libflashpocket_vm.so
/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk/bin/javac --release 8 -classpath "$SDK/platforms/android-35/android.jar" -d build/desktop-android-classes android-port/desktop/src/dev/flashpocket/desktop/DesktopVM.java
readelf -h build/desktop-native/libflashpocket_vm.so
readelf -d build/desktop-native/libflashpocket_vm.so
