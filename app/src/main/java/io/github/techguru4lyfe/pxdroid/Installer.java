package io.github.techguru4lyfe.pxdroid;


import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Downloads a system image from Google's server, checks it and unpacks it. Nothing in it is changed. */
final class Installer {
    /** stage 0 = download, 1 = check, 2 = unpack */
    interface Progress { void at(int stage, int percent); }

    /** room for the zip and the unpacked files */
    static final long NEEDED = 5000L << 20;

    private Installer() {}

    static boolean ready(File dir) { return new File(dir, "done").exists(); }

    static void install(Image im, File dir, Progress p) throws Exception {
        dir.mkdirs();
        File zip = new File(dir, "image.zip");
        for (int attempt = 0; ; attempt++) {
            try { download(im, zip, p); break; } catch (IOException e) { if (attempt == 4) throw e; Thread.sleep(2000); }
        }
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[1 << 18];
        long seen = 0;
        try (InputStream in = new FileInputStream(zip)) {
            for (int n; (n = in.read(buf)) > 0; ) { md.update(buf, 0, n); seen += n; p.at(1, (int) (seen * 100 / im.size)); }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format("%02x", b & 255));
        if (!hex.toString().equals(im.sha256)) { zip.delete(); throw new IOException("SHA-256 mismatch"); }
        long[] in = {0};
        try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(new FileInputStream(zip) {
            @Override public int read(byte[] b, int o, int l) throws IOException { int n = super.read(b, o, l); if (n > 0) in[0] += n; return n; }
        }, 1 << 18))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                String name = e.getName().substring(e.getName().lastIndexOf('/') + 1);
                if (name.equals("system.img") || name.equals("ramdisk.img") || name.equals("kernel-ranchu"))
                    sparse(z, new File(dir, name), () -> p.at(2, (int) (in[0] * 100 / im.size)));
            }
        }
        for (String f : new String[]{"system.img", "ramdisk.img", "kernel-ranchu"})
            if (!new File(dir, f).exists()) throw new IOException(f + " missing");
        new File(dir, "done").createNewFile();
        zip.delete();
    }

    /** Disk images are mostly empty: skip zero blocks so they take no space. */
    static void sparse(InputStream in, File out, Runnable tick) throws IOException {
        out.delete();
        byte[] b = new byte[1 << 16];
        long pos = 0;
        try (RandomAccessFile f = new RandomAccessFile(out, "rw")) {
            for (int blocks = 0; ; blocks++) {
                int n = 0;
                for (int r; n < b.length && (r = in.read(b, n, b.length - n)) > 0; ) n += r;
                if (n == 0) break;
                boolean zero = true;
                for (int i = 0; i < n; i++) if (b[i] != 0) { zero = false; break; }
                if (!zero) { f.seek(pos); f.write(b, 0, n); }
                pos += n;
                if (tick != null && (blocks & 255) == 0) tick.run();
                if (n < b.length) break;
            }
            f.setLength(pos);
        }
    }

    private static void download(Image im, File zip, Progress p) throws IOException {
        long have = zip.length();
        if (have == im.size) return;
        if (have > im.size) { zip.delete(); have = 0; }
        HttpURLConnection c = (HttpURLConnection) new URL(im.url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
        int code = c.getResponseCode();
        if (code != 200 && code != 206) throw new IOException("HTTP " + code);
        if (code == 200) have = 0;
        byte[] buf = new byte[1 << 17];
        try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(zip, have > 0)) {
            for (int n; (n = in.read(buf)) > 0; ) { o.write(buf, 0, n); have += n; p.at(0, (int) (have * 100 / im.size)); }
        }
        if (have != im.size) throw new IOException("incomplete download");
    }
}
