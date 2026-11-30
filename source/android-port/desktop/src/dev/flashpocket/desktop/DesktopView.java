package dev.flashpocket.desktop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Fixed-size Cacio framebuffer. All bridge calls share one permanent worker. */
public final class DesktopView extends View {
    // java.awt.event.InputEvent.BUTTON1_DOWN_MASK; Cacio's RobotPeer expects
    // AWT button masks, not Android button numbers (1, 2, 3).
    private static final int AWT_BUTTON1_DOWN_MASK = 1 << 10;
    private final int desktopWidth, desktopHeight;
    private static final ExecutorService bridge = Executors.newSingleThreadExecutor();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect destination = new Rect();
    private Bitmap frame;
    private Bitmap credits;
    private boolean firstFrame = true;
    private boolean firstVisibleFrame = true;
    private int frameNumber;
    private volatile boolean active;
    private volatile boolean closed;
    private volatile String error;
    public DesktopView(Context context, int width, int height) {
        super(context);
        if (width < 1 || height < 1 || (long) width * height > 16777216)
            throw new IllegalArgumentException("Invalid framebuffer size");
        desktopWidth = width;
        desktopHeight = height;
        setFocusableInTouchMode(true);
        setOnLongClickListener(new OnLongClickListener() { public boolean onLongClick(View v) {
            requestFocus();
            ((android.view.inputmethod.InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(DesktopView.this, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            return true;
        }});
    }
    /** Call only after the runtime has loaded Cacio and the native bridge. */
    public void startFrames() {
        if (active || closed) return;
        active = true;
        bridge.execute(new Runnable() { public void run() { DesktopNative.load(); }});
        post(poll);
    }
    private final Runnable poll = new Runnable() { public void run() {
        if (!active || closed) return;
        bridge.execute(new Runnable() { public void run() {
            try {
                final int[] pixels = DesktopNative.renderFrame();
                post(new Runnable() { public void run() {
                    if (!active || closed) return;
                    if (pixels != null) {
                        // Cacio returns raw TYPE_INT_RGB raster values, without alpha.
                        // Android ARGB_8888 otherwise treats these pixels as transparent.
                        int sampledNonBlack = 0;
                        final int sampleStep = 97;
                        for (int i = 0; i < pixels.length; i++) {
                            if (i % sampleStep == 0 && (pixels[i] & 0x00ffffff) != 0) sampledNonBlack++;
                            pixels[i] |= 0xff000000;
                        }
                        frameNumber++;
                        if (firstFrame) {
                            System.err.println("First Cacio framebuffer: " + pixels.length + " pixels; sampled nonblack=" + sampledNonBlack);
                            firstFrame = false;
                        }
                        if (sampledNonBlack > 0 && firstVisibleFrame) {
                            System.err.println("First nonblack Cacio frame=" + frameNumber + "; sampled nonblack=" + sampledNonBlack);
                            firstVisibleFrame = false;
                        } else if (frameNumber % 300 == 0) {
                            System.err.println("Cacio frame=" + frameNumber + "; sampled nonblack=" + sampledNonBlack);
                        }
                        if (pixels.length != desktopWidth * desktopHeight) {
                            error = "Cacio framebuffer dimensions differ from configured desktop";
                            active = false;
                        } else {
                            if (frame == null) frame = Bitmap.createBitmap(desktopWidth, desktopHeight, Bitmap.Config.ARGB_8888);
                            frame.setPixels(pixels, 0, desktopWidth, 0, 0, desktopWidth, desktopHeight);
                        }
                        invalidate();
                    }
                    if (active) postDelayed(poll, 33);
                }});
            } catch (final Throwable failure) {
                post(new Runnable() { public void run() {
                    error = failure.toString(); active = false; invalidate();
                }});
            }
        }});
    }};
    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(Color.DKGRAY);
        float scale = Math.min((float)getWidth()/desktopWidth, (float)getHeight()/desktopHeight);
        int w = Math.round(desktopWidth*scale), h = Math.round(desktopHeight*scale);
        destination.set((getWidth()-w)/2, (getHeight()-h)/2, (getWidth()+w)/2, (getHeight()+h)/2);
        if (frame != null) canvas.drawBitmap(frame, null, destination, paint);
        if (credits == null) {
            credits = Bitmap.createBitmap(200, 20, Bitmap.Config.ARGB_8888);
            Canvas creditCanvas = new Canvas(credits);
            Paint lettering = new Paint();
            lettering.setTypeface(android.graphics.Typeface.MONOSPACE);
            lettering.setTextAlign(Paint.Align.CENTER);
            lettering.setTextSize(9);
            lettering.setColor(Color.GREEN);
            creditCanvas.drawText("port made by f1ckingshit", 100, 8, lettering);
            lettering.setColor(Color.RED);
            creditCanvas.drawText("YouTube - @f1ckingshit", 100, 18, lettering);
        }
        Paint pixelPaint = new Paint();
        pixelPaint.setFilterBitmap(false);
        float creditScale = getResources().getDisplayMetrics().density * 0.85f;
        int cw = Math.round(200 * creditScale), ch = Math.round(20 * creditScale);
        canvas.drawBitmap(credits, null, new Rect((getWidth()-cw)/2, 2, (getWidth()+cw)/2, 2+ch), pixelPaint);
        if (error != null) { paint.setColor(Color.WHITE); paint.setTextSize(24); canvas.drawText(error, 10, 30, paint); }
    }
    private void input(final int type, final int a, final int b, final int c, final int d) {
        if (!active || closed) return;
        bridge.execute(new Runnable() { public void run() { DesktopNative.sendInput(type,a,b,c,d); }});
    }
    private final Runnable showKeyboard = new Runnable() { public void run() { performLongClick(); }};
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!active || destination.width()==0) return false;
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE &&
            action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) return true;
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_MOVE) removeCallbacks(showKeyboard);
        int x = Math.max(0, Math.min(desktopWidth-1, (int)((event.getX()-destination.left)*desktopWidth/destination.width())));
        int y = Math.max(0, Math.min(desktopHeight-1, (int)((event.getY()-destination.top)*desktopHeight/destination.height())));
        input(1003,x,y,0,0);
        if (action == MotionEvent.ACTION_DOWN) { requestFocus(); postDelayed(showKeyboard, 600); input(1006,AWT_BUTTON1_DOWN_MASK,1,0,0); }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
            input(1006,AWT_BUTTON1_DOWN_MASK,0,0,0);
        return true;
    }
    @Override public boolean onCheckIsTextEditor() { return true; }
    @Override public android.view.inputmethod.InputConnection onCreateInputConnection(android.view.inputmethod.EditorInfo info) {
        info.inputType = android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        info.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;
        return new android.view.inputmethod.BaseInputConnection(this, false) {
            @Override public boolean commitText(CharSequence text, int cursor) { sendText(text.toString()); return true; }
            @Override public boolean deleteSurroundingText(int before, int after) {
                for (int i=0;i<before;i++) { sendAwtKey(8,8,true); sendAwtKey(8,8,false); }
                return true;
            }
            @Override public boolean sendKeyEvent(android.view.KeyEvent event) {
                int key = event.getKeyCode()==android.view.KeyEvent.KEYCODE_ENTER ? 10 : event.getKeyCode()==android.view.KeyEvent.KEYCODE_DEL ? 8 : 0;
                if (key!=0) { sendAwtKey(key,key,event.getAction()==android.view.KeyEvent.ACTION_DOWN); return true; }
                return super.sendKeyEvent(event);
            }
        };
    }
    /** Unicode text forwarded according to the upstream Cacio input protocol. */
    public void sendText(String text) {
        for (int i=0; i<text.length(); i++) input(1000,text.charAt(i),0,0,0);
    }
    public void sendAwtKey(int character, int awtKeyCode, boolean down) {
        input(1005,character,awtKeyCode,down?1:0,0);
    }
    public void close() {
        active = false; closed = true; removeCallbacks(poll);
        // Keep the JNI worker alive across Activity recreation.
    }
}
