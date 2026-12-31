package io.github.techguru4lyfe.pxdroid;


import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import java.nio.ByteBuffer;

/**
 * Shows the guest's screen and turns fingers into guest touches. Gl draws into the surface by itself; the picture of
 * Android 7.1 is copied from the engine and drawn here.
 */
@SuppressLint("ViewConstructor")
final class ScreenView extends SurfaceView implements Choreographer.FrameCallback, SurfaceHolder.Callback {
    private final Engine engine;
    private final boolean gl;
    private Bitmap bitmap;
    private ByteBuffer pixels;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private boolean running, surface, fresh;
    Runnable onFirstFrame, onDead;

    ScreenView(Context c, Engine e) {
        super(c);
        engine = e;
        gl = e.model.image.gl();
        if (!gl) {
            bitmap = Bitmap.createBitmap(e.model.w, e.model.h, Bitmap.Config.RGB_565);
            pixels = ByteBuffer.allocateDirect(e.model.w * e.model.h * 2);
        }
        getHolder().setFixedSize(e.model.w, e.model.h);
        getHolder().addCallback(this);
    }

    void setRunning(boolean r) {
        if (r && !running) Choreographer.getInstance().postFrameCallback(this);
        running = r;
    }

    @Override public void doFrame(long t) {
        if (!running) return;
        boolean first = gl && Gl.frames() > 0;
        if (!gl && engine.frame(pixels)) {
            bitmap.copyPixelsFromBuffer(pixels);
            fresh = first = true;
        }
        if (fresh) draw();
        if (first && onFirstFrame != null) { onFirstFrame.run(); onFirstFrame = null; }
        if (onDead != null && engine.started && !engine.alive()) { Runnable d = onDead; onDead = null; d.run(); return; }
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void draw() {
        if (!surface) return;
        Canvas c = getHolder().lockCanvas();
        if (c == null) return;
        c.drawBitmap(bitmap, null, new Rect(0, 0, c.getWidth(), c.getHeight()), paint);
        getHolder().unlockCanvasAndPost(c);
        fresh = false;
    }

    /** As large as fits, always in the guest's proportions. */
    @Override protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs), gw = engine.model.w, gh = engine.model.h;
        if ((long) w * gh > (long) h * gw) w = (int) ((long) h * gw / gh);
        else h = (int) ((long) w * gh / gw);
        setMeasuredDimension(w, h);
    }

    @Override public void surfaceCreated(SurfaceHolder h) { }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { surface = fresh = true; if (gl) { fresh = false; Gl.window(h.getSurface()); } }
    @Override public void surfaceDestroyed(SurfaceHolder h) { surface = false; if (gl) Gl.window(null); }

    private void at(MotionEvent e, int i, boolean down) {
        int id = e.getPointerId(i);
        if (id >= 10) return;
        float x = e.getX(i) / Math.max(1, getWidth()), y = e.getY(i) / Math.max(1, getHeight());
        if (down) engine.down(id, x, y); else engine.move(id, x, y);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                at(e, e.getActionIndex(), true);
                break;
            case MotionEvent.ACTION_MOVE:
                for (int k = 0; k < e.getPointerCount(); k++) at(e, k, false);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerId(e.getActionIndex()) < 10) engine.up(e.getPointerId(e.getActionIndex()));
                break;
            case MotionEvent.ACTION_CANCEL:
                for (int k = 0; k < 10; k++) engine.up(k);
                break;
            default: return true;
        }
        engine.sync();
        return true;
    }
}
