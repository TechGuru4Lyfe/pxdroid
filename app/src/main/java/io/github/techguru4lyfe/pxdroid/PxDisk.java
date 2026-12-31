package io.github.techguru4lyfe.pxdroid;


import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;
import java.util.TimeZone;
import java.util.zip.GZIPInputStream;

/**
 * A small extra disk for Android 8.0 and newer (made by guest/mkpx.py). Its "odm" partition is a place these versions
 * look at by themselves, so Google's image stays as it is. Two files in it are blocks of 4096 bytes to be filled in here.
 */
final class PxDisk {
    private static final String BY_NAME = "/dev/block/platform/a003c00.virtio_mmio/by-name/";

    private PxDisk() {}

    static void build(Context c, File out, Model m) throws IOException {
        byte[] d;
        try (InputStream in = new GZIPInputStream(c.getAssets().open("px-disk.bin"))) { d = Ramdisk.readAll(in); }
        put(d, "prop", "ro.product.model=" + m.title + "\nro.product.device=" + m.code + "\nro.product.name=" + m.code
                + "\nro.product.brand=google\nro.product.manufacturer=Google\nro.sf.lcd_density=" + m.dpi
                + "\nqemu.sf.lcd_density=" + m.dpi + "\nqemu.hw.mainkeys=0\npersist.sys.timezone=" + TimeZone.getDefault().getID()
                + "\npersist.sys.locale=" + Locale.getDefault().toLanguageTag()
                // Android 8.0 decides about hardware drawing for all apps before the graphics driver has set this
                + "\nqemu.gles=1"
                // a watchdog that takes slow for stuck
                + "\nro.config.ringtone=Ring_Synth_04.ogg\nro.llk.enable=0\nro.khungtask.enable=0\n");
        // the emulated phone's own list would encrypt the data partition, which is only slow here
        String f = "/dev/block/vdc /data ext4 noatime,nosuid,nodev,errors=panic wait,check\n";
        if (m.image.api >= 29) f = logical(m.image) + f;
        if (m.image.api >= 30) f += metadata();
        put(d, "fstab", f);
        Files.write(out.toPath(), d);
    }

    /** What Android 10 and 11 mount before anything else. */
    static String firstMounts(Image im) {
        return logical(im) + (im.api >= 30 ? metadata() : "") + BY_NAME + "odm /odm ext4 ro wait,first_stage_mount\n";
    }

    private static String logical(Image im) {
        StringBuilder s = new StringBuilder();
        for (String p : im.api >= 30 ? new String[]{"system", "vendor", "product", "system_ext"} : new String[]{"system", "vendor"})
            s.append(p).append(" /").append(p).append(" ext4 ro,barrier=1 wait,logical,first_stage_mount\n");
        return s.toString();
    }

    private static String metadata() { return BY_NAME + "metadata /metadata ext4 noatime,nosuid,nodev wait,formattable,first_stage_mount\n"; }

    private static void put(byte[] d, String name, String text) throws IOException {
        byte[] mark = ("#PXDROID:" + name + ":").getBytes(StandardCharsets.US_ASCII), t = text.getBytes(StandardCharsets.UTF_8);
        if (t.length > 4096) throw new IOException(name + " too long");
        next:
        for (int i = 0; i + 4096 <= d.length; i += 4096) {
            for (int k = 0; k < mark.length; k++) if (d[i + k] != mark[k]) continue next;
            Arrays.fill(d, i, i + 4096, (byte) '\n');
            System.arraycopy(t, 0, d, i, t.length);
            return;
        }
        throw new IOException("px-disk.bin is damaged");
    }
}
