package dev.flashpocket.desktop;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.awt.EventQueue;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/** Runs inside HotSpot, never inside Android ART. */
public final class Bootstrap {
    private static native void showKeyboard();
    private static native void bindFileDialogs(Class<?> chooser);
    private static native void bindClipboard(Class<?> clipboard);

    /** Android Storage Access Framework bridge used by FFDec file dialogs. */
    public static native String requestFileDialog(int mode, String suggestedName);

    public static void main(String[] args) throws Throwable {
        Path home = Path.of(System.getProperty("flashpocket.home", ".")).toAbsolutePath();
        Files.createDirectories(home.resolve("config"));
        System.setProperty("user.home", System.getProperty("flashpocket.user.home", home.toString()));
        System.setProperty("jna.nosys", "true");
        Path temp = Path.of(System.getProperty("java.io.tmpdir"));
        Files.createDirectories(temp);
        Path probe = Files.createTempFile(temp, "ffdec-write-check-", ".tmp");
        Files.delete(probe);
        javax.imageio.ImageIO.setUseCache(false);
        System.err.println("JVM temporary directory verified: " + temp);
        System.err.println("LD_LIBRARY_PATH=" + System.getenv("LD_LIBRARY_PATH"));
        String bridge = System.getProperty("flashpocket.bridge");
        if (bridge == null || bridge.length() == 0) throw new IllegalStateException("AWT input/render bridge path is missing");
        System.load(bridge); // Load once in HotSpot as well as Android ART; JNI_OnLoad binds both VMs.
        bindClipboard(Class.forName("com.github.caciocavallosilano.cacio.ctc.CTCClipboard"));
        System.err.println("Cacio clipboard JNI registered");
        Class<?> ffdecMain = Class.forName("com.jpexs.decompiler.flash.gui.Main");
        bindFileDialogs(Class.forName("com.jpexs.decompiler.flash.gui.FileChooser", true, ffdecMain.getClassLoader()));
        System.err.println("FFDec file chooser JNI explicitly registered 0.7.26");
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("focusOwner", event -> {
            Object target = event.getNewValue();
            if (target instanceof javax.swing.text.JTextComponent && ((javax.swing.text.JTextComponent)target).isEditable()) showKeyboard();
        });
        System.err.println("SAF adapter 0.7.23 bootstrap ready");
        System.err.println("Flash Pocket desktop bootstrap; Java " + System.getProperty("java.version"));
        java.util.Timer diagnostics = new java.util.Timer("FFDec-HotSpot-diagnostics", true);
        System.err.println("HotSpot GUI diagnostics timer armed; delay=15000ms");
        diagnostics.schedule(new java.util.TimerTask() {
            public void run() {
                System.err.println("HotSpot GUI diagnostics: windows=" + java.awt.Window.getWindows().length);
                for (java.awt.Window window : java.awt.Window.getWindows()) {
                    System.err.println("AWT window " + window.getClass().getName()
                        + " visible=" + window.isVisible() + " showing=" + window.isShowing()
                        + " bounds=" + window.getBounds());
                }
                for (java.util.Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
                    System.err.println("HotSpot thread " + entry.getKey().getName() + " " + entry.getKey().getState());
                    for (StackTraceElement frame : entry.getValue()) System.err.println("  at " + frame);
                }
            }
        }, 15000);
        try {
            Class.forName("com.jpexs.decompiler.flash.gui.Main")
                .getMethod("main", String[].class).invoke(null, (Object) args);
        } catch (InvocationTargetException ex) {
            throw ex.getCause();
        }
    }

    public static javax.swing.JComponent safeTitlePane(java.awt.Window window) {
        try {
            Object pane = Class.forName("org.pushingpixels.substance.api.SubstanceLookAndFeel")
                .getMethod("getTitlePaneComponent", java.awt.Window.class).invoke(null, window);
            return pane == null ? new javax.swing.JPanel() : (javax.swing.JComponent) pane;
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    /** Open a SAF-copied file through FFDec on the AWT event thread. */
    public static void openFile(final String path) throws Exception {
        final Class<?> main = Class.forName("com.jpexs.decompiler.flash.gui.Main");
        final Method open = main.getMethod("openFile", String.class, String.class);
        EventQueue.invokeLater(new Runnable() {
            public void run() {
                try { open.invoke(null, path, new File(path).getName()); }
                catch (Throwable error) { error.printStackTrace(); }
            }
        });
    }
}
