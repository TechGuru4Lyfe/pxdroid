package io.github.techguru4lyfe.pxdroid;


import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.TimeZone;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The kernel accepts several ramdisks in a row, later files win. Google's ramdisk goes first, untouched, then a
 * small one with the model's name, on-screen buttons and the clock.
 */
final class Ramdisk {
    private Ramdisk() {}

    /** Android 7.1 */
    static void build(File google, File out, Model m, byte[] egl) throws IOException {
        byte[] cpio;
        try (InputStream in = new GZIPInputStream(new FileInputStream(google))) { cpio = readAll(in); }
        String props = "ro.product.model=" + m.title + "\nro.product.device=" + m.code + "\nro.product.name=" + m.code
                + "\nro.product.brand=google\nqemu.hw.mainkeys=0\nqemu.sf.fake_camera=none\n" + text(find(cpio, "default.prop"));
        String rc = text(find(cpio, "init.ranchu-noencrypt.rc")) + "\n"
                + "on fs\n"
                // our small library stands in front of the image's software GL driver, see guest/egl_shim.c
                + "    copy /system/lib64/egl/libGLES_android.so /pxegl/orig.so\n"
                + "    chmod 0644 /pxegl/orig.so\n"
                + "    mount none /pxegl/shim.so /system/lib64/egl/libGLES_android.so bind\n"
                + "on post-fs-data\n"
                + "    exec - root root -- /system/bin/date ${ro.kernel.pxtime}\n"
                + "on boot\n"
                + "    setprop persist.sys.timezone " + TimeZone.getDefault().getID() + "\n"
                + "on property:sys.boot_completed=1\n"
                + "    exec u:r:su:s0 root root -- /system/bin/sh /system/bin/settings put secure show_ime_with_hard_keyboard 1\n"
                + "    exec u:r:su:s0 root root -- /system/bin/sh /system/bin/settings put system screen_off_timeout 1800000\n"
                // a slow first start can outlast the default timeout: do not greet the user with a dark screen
                + "    exec u:r:su:s0 root root -- /system/bin/sh /system/bin/input keyevent 224\n";
        ByteArrayOutputStream c = new ByteArrayOutputStream();
        entry(c, 1, "default.prop", 0100644, props.getBytes(StandardCharsets.UTF_8));
        entry(c, 2, "init.ranchu-noencrypt.rc", 0100750, rc.getBytes(StandardCharsets.UTF_8));
        entry(c, 3, "pxegl", 040755, new byte[0]);
        entry(c, 4, "pxegl/shim.so", 0100644, egl);
        append(google, out, c, 5);
    }

    /** Android 8.0, 10 and 11: the rest is on the small extra disk (PxDisk), they only have to find it. */
    static void build(File google, File out, Image im) throws IOException {
        ByteArrayOutputStream c = new ByteArrayOutputStream();
        if (im.api == 26) entry(c, 1, "odm", 040755, new byte[0]);
        else {
            byte[] f = PxDisk.firstMounts(im).getBytes(StandardCharsets.US_ASCII);
            entry(c, 1, "fstab.ranchu", 0100640, f);
            if (im.api == 30) entry(c, 2, "first_stage_ramdisk/fstab.ranchu", 0100640, f);
        }
        append(google, out, c, 3);
    }

    private static void append(File google, File out, ByteArrayOutputStream c, int ino) throws IOException {
        entry(c, ino, "TRAILER!!!", 0, new byte[0]);
        try (OutputStream o = new FileOutputStream(out)) {
            o.write(Files.readAllBytes(google.toPath()));
            o.write(new byte[(int) (-google.length() & 511)]);
            GZIPOutputStream z = new GZIPOutputStream(o);
            c.writeTo(z);
            z.finish();
        }
    }

    private static String text(byte[] b) { return new String(b, StandardCharsets.UTF_8); }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[1 << 16];
        for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
        return o.toByteArray();
    }

    private static int hex(byte[] c, int at) { return (int) Long.parseLong(new String(c, at, 8, StandardCharsets.US_ASCII), 16); }

    private static byte[] find(byte[] c, String want) throws IOException {
        for (int p = 0; p + 110 < c.length; ) {
            int size = hex(c, p + 54), nl = hex(c, p + 94);
            String name = new String(c, p + 110, nl - 1, StandardCharsets.UTF_8);
            int data = (p + 110 + nl + 3) & ~3;
            if (name.equals(want)) return java.util.Arrays.copyOfRange(c, data, data + size);
            if (name.equals("TRAILER!!!")) break;
            p = (data + size + 3) & ~3;
        }
        throw new IOException(want + " missing in ramdisk");
    }

    private static void entry(ByteArrayOutputStream o, int ino, String name, int mode, byte[] d) {
        byte[] n = (name + "\0").getBytes(StandardCharsets.UTF_8);
        int[] f = {900000 + ino, mode, 0, 0, 1, 0, d.length, 0, 0, 0, 0, n.length, 0};
        StringBuilder h = new StringBuilder("070701");
        for (int v : f) h.append(String.format("%08X", v));
        byte[] hb = h.toString().getBytes(StandardCharsets.US_ASCII);
        o.write(hb, 0, hb.length);
        o.write(n, 0, n.length);
        while ((o.size() & 3) != 0) o.write(0);
        o.write(d, 0, d.length);
        while ((o.size() & 3) != 0) o.write(0);
    }
}
