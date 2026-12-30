package io.github.techguru4lyfe.pxdroid;


import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import java.nio.ByteBuffer;

/** Shows the guest's screen and turns fingers into guest touches. */
final class ScreenView extends View implements Choreographer.FrameCallback {
    private final Engine engine;
    private final Bitmap bitmap;
    private final ByteBuffer pixels;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect dst = new Rect();
    private boolean running;
    Runnable onFirstFrame, onDead;

    ScreenView(Context c, Engine e) {
        super(c);
        engine = e;
        bitmap = Bitmap.createBitmap(e.model.w, e.model.h, Bitmap.Config.RGB_565);
        pixels = ByteBuffer.allocateDirect(e.model.w * e.model.h * 2);
    }

    void setRunning(boolean r) {
        if (r && !running) Choreographer.getInstance().postFrameCallback(this);
        running = r;
    }

    @Override public void doFrame(long t) {
        if (!running) return;
        if (engine.frame(pixels)) {
            bitmap.copyPixelsFromBuffer(pixels);
            invalidate();
            if (onFirstFrame != null) { onFirstFrame.run(); onFirstFrame = null; }
        } else if (onDead != null && engine.started && !engine.alive()) { onDead.run(); onDead = null; }
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float s = Math.min(w / (float) engine.model.w, h / (float) engine.model.h);
        int dw = Math.round(engine.model.w * s), dh = Math.round(engine.model.h * s), x = (w - dw) / 2, y = (h - dh) / 2;
        dst.set(x, y, x + dw, y + dh);
    }

    @Override protected void onDraw(Canvas c) { c.drawBitmap(bitmap, null, dst, paint); }

    private int gx(float x) { return Math.max(0, Math.min(engine.model.w - 1, (int) ((x - dst.left) * engine.model.w / dst.width()))); }
    private int gy(float y) { return Math.max(0, Math.min(engine.model.h - 1, (int) ((y - dst.top) * engine.model.h / dst.height()))); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex(), id = e.getPointerId(i);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (id < 10) engine.down(id, gx(e.getX(i)), gy(e.getY(i)));
                break;
            case MotionEvent.ACTION_MOVE:
                for (int k = 0; k < e.getPointerCount(); k++)
                    if (e.getPointerId(k) < 10) engine.move(e.getPointerId(k), gx(e.getX(k)), gy(e.getY(k)));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (id < 10) engine.up(id);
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
