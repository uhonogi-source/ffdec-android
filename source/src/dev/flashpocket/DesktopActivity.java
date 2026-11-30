package dev.flashpocket;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Toast;
import dev.flashpocket.desktop.DesktopCallbacks;
import dev.flashpocket.desktop.DesktopVM;
import dev.flashpocket.desktop.DesktopView;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.ArrayList;
import java.util.Locale;
import android.database.Cursor;
import android.provider.OpenableColumns;

/** Full-screen host for the original Swing FFDec desktop interface. */
public final class DesktopActivity extends Activity {
    private DesktopView desktop;
    private final AtomicBoolean starting = new AtomicBoolean(false);
    private volatile boolean destroyed;
    private File runtime;
    private File payload;
    private static final int REQUEST_DESKTOP_FILE = 75;
    private volatile int desktopFileDialogMode;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        startDiagnosticLog();
        DesktopCallbacks.attach(this);
        getWindow().getDecorView().setSystemUiVisibility(
            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
            | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        desktop = new DesktopView(this, 1280, 720);
        desktop.setKeepScreenOn(true);
        setContentView(desktop);
        if (android.os.Build.VERSION.SDK_INT >= 23
            && (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED)) {
            requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 74);
        } else {
            prepareAndStart();
        }
        desktop.postDelayed(new Runnable() { public void run() {
            System.err.println("Launch watchdog: thread stacks after 20 seconds");
            for (java.util.Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
                System.err.println("Thread " + entry.getKey().getName() + " " + entry.getKey().getState());
                for (StackTraceElement line : entry.getValue()) System.err.println("  at " + line);
            }
        }}, 20000);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) getWindow().getDecorView().setSystemUiVisibility(
            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
            | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 74) {
            boolean granted = grantResults.length >= 2
                && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
                && grantResults[1] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            System.err.println("Shared storage permission=" + granted);
            prepareAndStart();
        }
    }

    private void logStatus(String message) { System.err.println(message); }

    private void startDiagnosticLog() {
        try {
            File log = new File(getFilesDir(), "ffdec-launch.log");
            java.io.FileDescriptor fd = android.system.Os.open(log.getAbsolutePath(),
                android.system.OsConstants.O_WRONLY | android.system.OsConstants.O_CREAT | android.system.OsConstants.O_TRUNC, 0600);
            try { android.system.Os.dup2(fd, 1); android.system.Os.dup2(fd, 2); }
            finally { android.system.Os.close(fd); }
            final java.io.PrintStream stream = new java.io.PrintStream(new java.io.FileOutputStream(log, true), true, "UTF-8");
            System.setOut(stream);
            System.setErr(stream);
            try {
                new ProcessBuilder("/system/bin/logcat", "-v", "threadtime", "-b", "main", "-b", "system", "-b", "crash", "--pid=" + android.os.Process.myPid())
                    .redirectErrorStream(true).redirectOutput(new File(getFilesDir(), "ffdec-native.log")).start();
            } catch (Throwable logFailure) { logFailure.printStackTrace(System.err); }
            System.err.println("Flash Pocket diagnostics " + new java.util.Date());
            System.err.println("Android " + android.os.Build.VERSION.RELEASE + " SDK " + android.os.Build.VERSION.SDK_INT);
            System.err.println("ABI " + java.util.Arrays.toString(android.os.Build.SUPPORTED_ABIS));
            final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                public void uncaughtException(Thread thread, Throwable failure) {
                    System.err.println("Uncaught on " + thread.getName()); failure.printStackTrace(System.err); System.err.flush();
                    if (previous != null) previous.uncaughtException(thread, failure);
                    else android.os.Process.killProcess(android.os.Process.myPid());
                }
            });
        } catch (Throwable failure) { android.util.Log.e("FlashPocket", "Cannot create launch log", failure); }
    }

    private void prepareAndStart() {
        if (!starting.compareAndSet(false, true)) return;
        new Thread(new Runnable() { public void run() {
            try {
                runtime = new File(getFilesDir(), "ffdec-runtime");
                payload = new File(getFilesDir(), "ffdec-desktop");
                System.err.println("Installing runtime");
                installAssets("runtime", runtime);
                linkRuntimeLibraries();
                installAssets("desktop", payload);
                System.err.println("Assets ready; nativeDir=" + getApplicationInfo().nativeLibraryDir);
                System.err.println("Building JVM options");
                String[] options = makeVmOptions();
                System.err.println("Loading AWT bridge in Android ART before HotSpot");
                dev.flashpocket.desktop.DesktopNative.load();
                System.err.println("Loading launcher library");
                DesktopVM.load();
                System.err.println("Launcher loaded; checking JVM state");
                if (DesktopVM.isRunning()) {
                    runOnUiThread(new Runnable() { public void run() {
                        if (!destroyed) { desktop.startFrames(); logStatus("Возвращено окно FFDec."); }
                    }});
                    return;
                }
                runOnUiThread(new Runnable() { public void run() { logStatus("Запускаю оригинальный FFDec 26.6.0…"); }});
                Thread vm = new Thread(new Runnable() { public void run() {
                    try { System.err.println("Entering DesktopVM.start"); DesktopVM.start(runtime, getApplicationInfoNativeLibraryDir(), options); System.err.println("DesktopVM.start returned"); }
                    catch (final Throwable t) { showError("JVM/FFDec завершился с ошибкой", t); }
                }}, "FFDec-JVM");
                vm.setDaemon(true);
                vm.start();
                runOnUiThread(new Runnable() { public void run() { awaitDesktopReady(); }});
            } catch (final Throwable t) { showError("Не удалось подготовить среду FFDec", t); }
        }}, "FFDec-setup").start();
    }

    private void awaitDesktopReady() {
        if (destroyed) return;
        if (DesktopVM.isRunning()) {
            System.err.println("JVM bootstrap ready; starting framebuffer");
            desktop.startFrames();
            logStatus("JVM запущена. Ожидаю окно FFDec.");
        } else {
            desktop.postDelayed(new Runnable() { public void run() { awaitDesktopReady(); } }, 500);
        }
    }

    /** Starts the Android picker for an Open/Save command issued inside FFDec. */
    public void requestDesktopFileDialog(int mode, String suggestedName) {
        desktopFileDialogMode = mode;
        boolean save = (mode & 1) != 0;
        Intent intent = new Intent(save ? android.content.Intent.ACTION_CREATE_DOCUMENT
            : android.content.Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        if ((mode & 2) != 0) intent.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true);
        if (save && suggestedName != null && suggestedName.length() > 0)
            intent.putExtra(android.content.Intent.EXTRA_TITLE, suggestedName);
        try {
            startActivityForResult(intent, REQUEST_DESKTOP_FILE);
        } catch (Throwable error) {
            System.err.println("Could not start Android file picker: " + error);
            DesktopCallbacks.fileDialogResult(null, true);
        }
    }

    private String displayName(android.net.Uri uri, int index) {
        String name = null;
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        } catch (Throwable ignored) { }
        if (name == null || name.length() == 0) name = "selected-" + index + ".swf";
        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.length() == 0) name = "selected-" + index + ".swf";
        return name;
    }

    private File copySelectedUri(android.net.Uri uri, File directory, int index) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new IOException("Не удалось создать каталог выбранного файла");
        String name = displayName(uri, index);
        File target = new File(directory, System.currentTimeMillis() + "-" + index + "-" + name);
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new java.io.FileOutputStream(target)) {
            if (in == null) throw new IOException("Не удалось открыть выбранный файл");
            byte[] buffer = new byte[65536];
            long total = 0;
            int count;
            while ((count = in.read(buffer)) != -1) {
                total += count;
                if (total > 512L * 1024L * 1024L) throw new IOException("Файл больше 512 МиБ");
                out.write(buffer, 0, count);
            }
        }
        return target;
    }

    private File prepareExportTarget(android.net.Uri uri, File directory, int index) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new IOException("Не удалось создать каталог экспорта");
        return new File(directory, System.currentTimeMillis() + "-" + index + "-" + displayName(uri, index));
    }

    private ArrayList<android.net.Uri> selectedUris(android.content.Intent data) {
        ArrayList<android.net.Uri> result = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++)
                result.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) result.add(data.getData());
        return result;
    }

    private void publishExport(final File source, final android.net.Uri destination) {
        Runnable task = new Runnable() {
            @Override public void run() {
                try {
                    long deadline = System.currentTimeMillis() + 120000L;
                    long previous = -1;
                    int stable = 0;
                    while (System.currentTimeMillis() < deadline) {
                        if (source.isFile()) {
                            long length = source.length();
                            if (length == previous) stable++; else stable = 0;
                            previous = length;
                            if (stable >= 3) {
                                try (InputStream in = new java.io.FileInputStream(source);
                                     OutputStream out = getContentResolver().openOutputStream(destination, "wt")) {
                                    if (out == null) throw new IOException("Не удалось открыть файл назначения");
                                    byte[] buffer = new byte[65536];
                                    int count;
                                    while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                                }
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        Toast.makeText(DesktopActivity.this, "Файл экспортирован", Toast.LENGTH_LONG).show();
                                    }
                                });
                                return;
                            }
                        }
                        Thread.sleep(400L);
                    }
                    throw new IOException("FFDec не создал файл экспорта вовремя");
                } catch (final Throwable error) {
                    System.err.println("Export copy failed: " + error);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            Toast.makeText(DesktopActivity.this, "Не удалось передать экспорт в выбранное место", Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        };
        new Thread(task, "FFDec-export").start();
    }

    @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQUEST_DESKTOP_FILE) {
            final int mode = desktopFileDialogMode;
            if (result != RESULT_OK || data == null) {
                DesktopCallbacks.fileDialogResult(null, true);
                return;
            }
            new Thread(new Runnable() { public void run() {
                try {
                    ArrayList<android.net.Uri> uris = selectedUris(data);
                    if (uris.isEmpty()) throw new IOException("Файл не выбран");
                    boolean save = (mode & 1) != 0;
                    File directory = new File(getFilesDir(), save ? "exports" : "imports");
                    StringBuilder paths = new StringBuilder();
                    for (int i = 0; i < uris.size(); i++) {
                        File local = save ? prepareExportTarget(uris.get(i), directory, i)
                            : copySelectedUri(uris.get(i), directory, i);
                        if (i > 0) paths.append('\n');
                        paths.append(local.getAbsolutePath());
                        if (save) publishExport(local, uris.get(i));
                    }
                    DesktopCallbacks.fileDialogResult(paths.toString(), false);
                } catch (final Throwable failure) {
                    System.err.println("Android file dialog failed: " + failure);
                    DesktopCallbacks.fileDialogResult(null, true);
                    showError("Не удалось обработать выбранный файл", failure);
                }
            }}, "FFDec-file-dialog").start();
            return;
        }
        if (request != 73 || result != RESULT_OK || data == null || data.getData() == null) return;
        final android.net.Uri uri = data.getData();
        new Thread(new Runnable() { public void run() {
            try {
                File imports = new File(getFilesDir(), "imports");
                File selected = copySelectedUri(uri, imports, 0);
                DesktopVM.openFile(selected.getAbsolutePath());
                runOnUiThread(new Runnable() { public void run() { logStatus("SWF передан в FFDec"); }});
            } catch (final Throwable failure) { showError("Не удалось открыть SWF в FFDec", failure); }
        }}, "FFDec-import").start();
    }

    private File getApplicationInfoNativeLibraryDir() { return new File(getApplicationInfo().nativeLibraryDir); }

    private void installAssets(String assetRoot, File destination) throws IOException {
        String revision = "runtime".equals(assetRoot) ? "1" : "desktop-v7-saf-27";
        File marker = new File(destination, ".installed-" + revision);
        if (marker.isFile()) return;
        if ("desktop".equals(assetRoot) && destination.exists()) {
            System.err.println("Refreshing FFDec desktop payload to " + revision);
            deleteTree(destination);
        }
        copyTree(assetRoot, destination);
        if ("runtime".equals(assetRoot) && (!destination.isDirectory() || !new File(destination, "lib/modules").isFile()))
            throw new IOException("Встроенный runtime неполный: lib/modules не найден");
        if ("runtime".equals(assetRoot) && !new File(getApplicationInfo().nativeLibraryDir, "libjvm.so").isFile())
            throw new IOException("В APK отсутствует Android ARM64 libjvm.so");
        marker.createNewFile();
    }

    private void deleteTree(File file) throws IOException {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Не удалось прочитать каталог " + file);
            for (File child : children) deleteTree(child);
        }
        if (!file.delete()) throw new IOException("Не удалось обновить ресурсы FFDec: " + file);
    }

    private void copyTree(String source, File destination) throws IOException {
        String[] names;
        try { names = getAssets().list(source); } catch (Exception e) { names = null; }
        if (names != null && names.length > 0) {
            if (!destination.isDirectory() && !destination.mkdirs()) throw new IOException("Не удалось создать " + destination);
            for (String name : names) copyTree(source + "/" + name, new File(destination, name));
            return;
        }
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Не удалось создать " + parent);
        try (InputStream in = getAssets().open(source); OutputStream out = new java.io.FileOutputStream(destination)) {
            byte[] buffer = new byte[65536]; int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        }
    }

    private void linkRuntimeLibraries() throws Exception {
        File lib = new File(runtime, "lib");
        File server = new File(lib, "server");
        if (!server.isDirectory() && !server.mkdirs()) throw new IOException("Cannot create " + server);
        File nativeRoot = getApplicationInfoNativeLibraryDir();
        File[] libraries = nativeRoot.listFiles();
        if (libraries == null) throw new IOException("Native library directory unavailable");
        for (File library : libraries) {
            if (!library.getName().endsWith(".so")) continue;
            File target = new File(lib, library.getName());
            // exists() follows symlinks: an APK update leaves dangling links to
            // the removed installation directory. Inspect the link itself.
            java.nio.file.Path link = target.toPath();
            if (java.nio.file.Files.isSymbolicLink(link)) {
                String previous = android.system.Os.readlink(target.getAbsolutePath());
                if (!previous.equals(library.getAbsolutePath())) {
                    java.nio.file.Files.delete(link);
                    android.system.Os.symlink(library.getAbsolutePath(), target.getAbsolutePath());
                }
            } else if (!target.exists()) {
                android.system.Os.symlink(library.getAbsolutePath(), target.getAbsolutePath());
            }
            if (library.getName().equals("libjvm.so")) {
                File vm = new File(server, "libjvm.so");
                // HotSpot resolves symlinks when discovering its installation.
                // Keep the actual mapped ELF below java.home/lib/server.
                if (!vm.getCanonicalPath().equals(vm.getAbsolutePath()) || vm.length() != library.length()) {
                    if ((vm.exists() || java.nio.file.Files.isSymbolicLink(vm.toPath())) && !vm.delete())
                        throw new IOException("Cannot replace JVM link: " + vm);
                    try (InputStream in = new java.io.FileInputStream(library);
                         OutputStream out = new java.io.FileOutputStream(vm)) {
                        byte[] buffer = new byte[65536]; int count;
                        while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                    }
                    if (!vm.setExecutable(true, true)) throw new IOException("Cannot set JVM permissions");
                }
                System.err.println("HotSpot canonical file=" + vm.getCanonicalPath());
            }
        }
        for (String required : new String[]{"modules", "libjava.so", "libjimage.so", "server/libjvm.so"}) {
            File file = new File(lib, required);
            if (!file.isFile() || !file.canRead()) throw new IOException("JRE file unavailable: " + file);
            System.err.println("JRE verified: " + file + " bytes=" + file.length());
        }
    }

    private String[] makeVmOptions() {
        File temp = new File(getCacheDir(), "ffdec-tmp");
        if (!temp.isDirectory() && !temp.mkdirs())
            throw new IllegalStateException("Cannot create JVM temporary directory: " + temp);
        if (!temp.canWrite()) throw new IllegalStateException("JVM temporary directory is not writable: " + temp);
        String javaHome = runtime.getAbsolutePath();
        File downloads = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
        if (!downloads.isDirectory() && !downloads.mkdirs())
            System.err.println("Could not create Downloads directory: " + downloads);
        String nativeDir = getApplicationInfo().nativeLibraryDir;
        String bridge = new File(nativeDir, "libflashpocket_awt.so").getAbsolutePath();
        String cacio = payload.getAbsolutePath() + "/cacio/";
        String cp = payload.getAbsolutePath() + "/bootstrap.jar:" + payload.getAbsolutePath() + "/ffdec.jar:" + payload.getAbsolutePath() + "/lib/*";
        return new String[] {
            "-XX:ErrorFile=" + new File(getFilesDir(), "ffdec-hotspot-error.log").getAbsolutePath(),
            "-Djava.home=" + javaHome,
            "-Djava.io.tmpdir=" + temp.getAbsolutePath(),
            "-Dsun.boot.library.path=" + javaHome + "/lib",
            "-Djava.library.path=" + nativeDir,
            "-Dflashpocket.home=" + new File(getFilesDir(), "ffdec-home").getAbsolutePath(),
            "-Dflashpocket.user.home=" + downloads.getAbsolutePath(),
            "-Dflashpocket.bridge=" + bridge,
            "-Djna.nosys=true",
            "-Djava.awt.headless=false",
            "-Dcacio.managed.screensize=1280x720",
            "-Dcacio.font.fontmanager=sun.awt.X11FontManager",
            "-Dcacio.font.fontscaler=sun.font.FreetypeFontScaler",
            "-Dawt.toolkit=com.github.caciocavallosilano.cacio.ctc.CTCToolkit",
            "-Djava.awt.graphicsenv=com.github.caciocavallosilano.cacio.ctc.CTCGraphicsEnvironment",
            "-Djava.system.class.loader=com.github.caciocavallosilano.cacio.ctc.CTCPreloadClassLoader",
            "-Xbootclasspath/a:" + cacio + "cacio-shared-1.18-SNAPSHOT.jar:" + cacio + "cacio-tta-1.18-SNAPSHOT.jar",
            "-Djava.class.path=" + cp,
            "--add-exports=java.desktop/java.awt=ALL-UNNAMED",
            "--add-exports=java.desktop/java.awt.peer=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt.image=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED",
            "--add-exports=java.desktop/java.awt.dnd.peer=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt.event=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt.datatransfer=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.font=ALL-UNNAMED",
            "--add-exports=java.base/sun.security.action=ALL-UNNAMED",
            "--add-opens=java.base/java.util=ALL-UNNAMED",
            "--add-opens=java.desktop/java.awt=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.font=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.java2d=ALL-UNNAMED",
            "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
            "--add-opens=java.base/java.net=ALL-UNNAMED"
        };
    }

    private void showError(final String title, final Throwable error) {
        error.printStackTrace(System.err);
        runOnUiThread(new Runnable() { public void run() {
            if (destroyed) return;
            logStatus(title + ": " + error);
            new AlertDialog.Builder(DesktopActivity.this).setTitle(title).setMessage(error.toString())
                .setPositiveButton("Закрыть", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { finish(); }}).show();
        }});
    }

    @Override protected void onDestroy() {
        destroyed = true;
        DesktopCallbacks.detach();
        if (desktop != null) desktop.close();
        super.onDestroy();
    }
}
