package dev.flashpocket.desktop;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import java.lang.ref.WeakReference;

/** Static callback names form part of the native bridge ABI. */
public final class DesktopCallbacks {
    private static WeakReference<Activity> owner = new WeakReference<>(null);
    public static void attach(Activity activity) { owner = new WeakReference<>(activity); }
    public static void detach() { owner.clear(); }
    public static void openLink(final String uri) {
        final Activity activity = owner.get();
        if(activity == null) return;
        activity.runOnUiThread(new Runnable() { public void run() {
            try {
                Uri target = Uri.parse(uri);
                if (!"https".equals(target.getScheme()) && !"http".equals(target.getScheme()))
                    throw new IllegalArgumentException("Unsupported link scheme");
                activity.startActivity(new Intent(Intent.ACTION_VIEW, target));
            } catch (Exception e) { Log.e("FlashPocketDesktop", "Cannot open link", e); }
        }});
    }
    public static void openPath(String path) {
        // Used by the Cacio bridge for links or paths requested by desktop code.
        Log.i("FlashPocketDesktop", "Desktop requested path: " + path);
    }

    /** Called from the embedded HotSpot FileChooser through JNI. */
    public static void requestFileDialog(final int mode, final String suggestedName) {
        final Activity activity = owner.get();
        if (activity == null) return;
        activity.runOnUiThread(new Runnable() { public void run() {
            if (activity instanceof dev.flashpocket.DesktopActivity)
                ((dev.flashpocket.DesktopActivity) activity).requestDesktopFileDialog(mode, suggestedName);
            else Log.e("FlashPocketDesktop", "Desktop Activity is unavailable for file picker");
        }});
    }
    public static void showKeyboard() {
        final Activity activity = owner.get();
        if (activity == null) return;
        activity.runOnUiThread(new Runnable() { public void run() {
            android.view.View view = activity.getWindow().getDecorView().findFocus();
            if (view != null) {
                view.requestFocus();
                ((android.view.inputmethod.InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(view, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        }});
    }
    public static native void fileDialogResult(String path, boolean canceled);
    public static void querySystemClipboard() {
        final Activity activity = owner.get();
        if (activity == null) {
            new Thread(new Runnable() { public void run() { clipboardReceived(null); }}).start();
            return;
        }
        activity.runOnUiThread(new Runnable() { public void run() {
            String text = null;
            try {
                ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence value = clip.getItemAt(0).coerceToText(activity);
                    if (value != null) text = value.toString();
                }
            } catch (RuntimeException e) { Log.w("FlashPocketDesktop", "Clipboard unavailable", e); }
            finally { clipboardReceived(text); }
        }});
    }
    private static native void clipboardReceived(String text);

    public static void putClipboardData(final String data, final String mime) {
        final Activity activity = owner.get();
        if(activity == null) return;
        activity.runOnUiThread(new Runnable() { public void run() {
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if(clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("FFDec", data));
        }});
    }
}
