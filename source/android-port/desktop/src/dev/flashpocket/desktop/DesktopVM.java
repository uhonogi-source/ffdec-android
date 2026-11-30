package dev.flashpocket.desktop;

import java.io.File;

/** Run only on a worker thread in a dedicated Android desktop process. */
public final class DesktopVM {
    public static void load() { System.loadLibrary("flashpocket_vm"); }
    private DesktopVM() {}
    public static void start(File runtime, File nativeLibraryDir, String[] vmOptions) {
        // HotSpot derives its initial home from the dlopen pathname before
        // processing -Djava.home. Keep lib/server in that pathname.
        File library = new File(runtime, "lib/server/libjvm.so");
        if (!library.isFile()) throw new IllegalStateException(
            "Android ARM64 Java 17 runtime is missing: " + library);
        if (!new File(runtime, "lib/modules").isFile())
            throw new IllegalStateException("Incomplete Java 17 runtime: lib/modules missing");
        if (vmOptions == null) throw new IllegalArgumentException("Missing VM options");
        for (String option : vmOptions) {
            if (option == null || !option.startsWith("-"))
                throw new IllegalArgumentException("Expected JVM option, not main class or command argument");
        }
        System.loadLibrary("flashpocket_vm");
        try {
            android.system.Os.setenv("JAVA_HOME", runtime.getAbsolutePath(), true);
            android.system.Os.setenv("LD_LIBRARY_PATH", nativeLibraryDir.getAbsolutePath()
                + ":" + new File(runtime, "lib").getAbsolutePath()
                + ":" + new File(runtime, "lib/server").getAbsolutePath(), true);
        } catch (android.system.ErrnoException e) {
            throw new IllegalStateException("Cannot set embedded JAVA_HOME", e);
        }
        System.err.println("HotSpot dlopen path=" + library.getAbsolutePath());
        launch(library.getAbsolutePath(), vmOptions);
    }
    private static native int launch(String library, String[] options);
    public static native void openFile(String path);
    /** Delivers the Android SAF result to a blocked FFDec file dialog. */
    public static native void fileDialogResult(String path, boolean canceled);
    public static native boolean isRunning();
}
