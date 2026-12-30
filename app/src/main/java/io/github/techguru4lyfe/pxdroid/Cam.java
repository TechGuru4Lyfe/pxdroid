package io.github.techguru4lyfe.pxdroid;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import java.nio.ByteBuffer;
import java.util.Collections;

/** Lends the phone's camera to the guest. Everything here runs on one thread of its own. */
final class Cam {
    /** the guest believes that both of its cameras are mounted like this */
    private static final int GUEST_ORIENTATION = 90;
    private static final long FRAME_NS = 60_000_000L;

    private final Context context;
    private final Link link;
    private final HandlerThread thread = new HandlerThread("camera");
    private final Handler handler;
    private boolean wanted, front, paused, opening;
    private int w, h, turn, session;
    private long last;
    private CameraDevice device;
    private ImageReader reader;

    Cam(Context c, Link l) {
        context = c;
        link = l;
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    void start(boolean front, int w, int h) { handler.post(() -> { shut(); this.front = front; this.w = w; this.h = h; wanted = true; open(); }); }
    void stop() { handler.post(() -> { wanted = false; shut(); }); }
    void retry() { handler.post(this::open); }
    void pause(boolean p) { handler.post(() -> { paused = p; if (p) shut(); else open(); }); }
    void close() { handler.post(() -> { wanted = false; shut(); thread.quitSafely(); }); }

    private void shut() {
        session++;
        opening = false;
        if (device != null) device.close();
        device = null;
        if (reader != null) reader.close();
        reader = null;
    }

    @SuppressLint("MissingPermission") private void open() {
        if (!wanted || paused || device != null || opening) return;
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { link.needs(Manifest.permission.CAMERA); return; }
        CameraManager m = context.getSystemService(CameraManager.class);
        try {
            String id = null;
            CameraCharacteristics c = null;
            for (String s : m.getCameraIdList()) {
                CameraCharacteristics k = m.getCameraCharacteristics(s);
                Integer f = k.get(CameraCharacteristics.LENS_FACING);
                if (f != null && f == (front ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK)) { id = s; c = k; break; }
            }
            if (id == null) return;
            StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size size = map == null ? null : pick(map.getOutputSizes(ImageFormat.YUV_420_888));
            if (size == null) return;
            Integer o = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
            turn = ((o == null ? 90 : o) - GUEST_ORIENTATION + 360) % 360;
            reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 3);
            reader.setOnImageAvailableListener(this::picture, handler);
            int mine = ++session;
            opening = true;
            m.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { if (mine != session) { d.close(); return; } opening = false; device = d; stream(mine); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); if (mine == session) shut(); }
                @Override public void onError(CameraDevice d, int e) { d.close(); if (mine == session) shut(); }
            }, handler);
        } catch (CameraAccessException | RuntimeException e) { shut(); }
    }

    /** The smallest size that covers the picture the guest wants, with the same shape if there is one. */
    private Size pick(Size[] all) {
        Size best = null;
        long score = Long.MAX_VALUE;
        if (all != null) for (Size s : all) {
            long area = (long) s.getWidth() * s.getHeight();
            boolean covers = s.getWidth() >= w && s.getHeight() >= h, shape = s.getWidth() * h == s.getHeight() * w;
            long v = area + (shape ? 0 : 1L << 32) + (covers ? 0 : 1L << 40);
            if (v < score) { score = v; best = s; }
        }
        return best;
    }

    @SuppressWarnings("deprecation") private void stream(int mine) {
        try {
            CaptureRequest.Builder r = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            r.addTarget(reader.getSurface());
            r.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            device.createCaptureSession(Collections.singletonList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (mine != session) return;
                    try { s.setRepeatingRequest(r.build(), null, handler); } catch (CameraAccessException | RuntimeException e) { shut(); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) { if (mine == session) shut(); }
            }, handler);
        } catch (CameraAccessException | RuntimeException e) { shut(); }
    }

    private void picture(ImageReader from) {
        Image i;
        try { i = from.acquireLatestImage(); } catch (RuntimeException e) { return; }
        if (i == null) return;
        try {
            long now = System.nanoTime();
            if (from != reader || now - last < FRAME_NS) return;
            last = now;
            link.picture(convert(i, w, h, turn));
        } catch (IllegalStateException ignored) {       // closed under our feet
        } finally { i.close(); }
    }

    /** Header (width, height), then planar Y, U, V: cut from the middle, scaled and turned by a multiple of 90 degrees. */
    static byte[] convert(Image i, int w, int h, int turn) {
        byte[] out = new byte[4 + w * h * 3 / 2];
        out[0] = (byte) w; out[1] = (byte) (w >> 8); out[2] = (byte) h; out[3] = (byte) (h >> 8);
        Image.Plane[] p = i.getPlanes();
        int pos = 4;
        for (int k = 0; k < 3; k++) {
            int s = k == 0 ? 1 : 2;
            ByteBuffer b = p[k].getBuffer();
            byte[] in = new byte[b.remaining()];
            b.get(in);
            plane(in, i.getWidth() / s, i.getHeight() / s, p[k].getRowStride(), p[k].getPixelStride(), out, pos, w / s, h / s, turn);
            pos += (w / s) * (h / s);
        }
        return out;
    }

    static void plane(byte[] in, int iw, int ih, int row, int px, byte[] out, int pos, int w, int h, int turn) {
        boolean side = turn == 90 || turn == 270;
        int rw = side ? h : w, rh = side ? w : h;           // the target as the sensor sees it
        float f = Math.min(iw / (float) rw, ih / (float) rh);
        float x0 = (iw - rw * f) / 2, y0 = (ih - rh * f) / 2;
        int[] xs = new int[rw], ys = new int[rh];
        for (int x = 0; x < rw; x++) xs[x] = Math.min(iw - 1, (int) (x0 + (x + .5f) * f)) * px;
        for (int y = 0; y < rh; y++) ys[y] = Math.min(ih - 1, (int) (y0 + (y + .5f) * f)) * row;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int sx = turn == 0 ? x : turn == 180 ? w - 1 - x : turn == 90 ? y : h - 1 - y;
            int sy = turn == 0 ? y : turn == 180 ? h - 1 - y : turn == 90 ? w - 1 - x : x;
            out[pos++] = in[ys[sy] + xs[sx]];
        }
    }
}
