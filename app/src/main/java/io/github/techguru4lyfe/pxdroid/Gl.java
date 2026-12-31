package io.github.techguru4lyfe.pxdroid;


import android.view.Surface;

/** The guest's OpenGL ES, run by this phone's own driver (gl/renderer.cpp). Android 8.0 and newer need it. */
final class Gl {
    static { System.loadLibrary("pxgl"); }

    private Gl() {}

    /** False when this phone's driver cannot do it. */
    static native boolean start(String socket, int w, int h, int dpi, int fps);
    /** null takes the picture away; returns once the old surface is no longer in use. */
    static native void window(Surface s);
    /** how many pictures the guest has shown so far */
    static native int frames();
    static native void stop();
}
