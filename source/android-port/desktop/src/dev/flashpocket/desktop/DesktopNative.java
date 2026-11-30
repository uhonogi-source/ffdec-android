package dev.flashpocket.desktop;

/** Android side of the Cacio bridge. Called on dedicated input/render threads. */
public final class DesktopNative {
    private DesktopNative() {}
    public static void load() { System.loadLibrary("flashpocket_awt"); }
    public static native int[] renderFrame();
    public static native void sendInput(int type, int i1, int i2, int i3, int i4);
}
