package io.github.techguru4lyfe.pxdroid;


import android.content.Context;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Starts QEMU with the virtual Pixel board and talks to it: frames by shared memory, touch and control by sockets. */
final class Engine {
    static final int KEY_VOLUME_DOWN = 114, KEY_VOLUME_UP = 115, KEY_POWER = 116, KEY_BACK = 158;
    private static final int HEADER = 4096, MAGIC = 0x31425846;

    final Model model;
    private final File work, images;
    private final ExecutorService out = Executors.newSingleThreadExecutor();
    private Process process;
    private LocalSocket touch, control;
    private OutputStream touchOut, controlOut;
    private ByteBuffer map;
    private int seq = -1;
    volatile Link link;
    private final Link.Listener listener;
    private volatile boolean stopped, paused;
    volatile boolean started;

    Engine(Context c, Model m, Link.Listener l) {
        model = m;
        listener = l;
        images = new File(c.getFilesDir(), m.image.dir);
        work = new File(c.getFilesDir(), m.code);
    }

    static File dataOf(Context c, Model m) { return new File(c.getFilesDir(), m.code); }

    void start(Context c) throws IOException, InterruptedException {
        work.mkdirs();
        File data = new File(work, "data.img"), cache = new File(work, "cache.img"), rd = new File(work, "ramdisk.img");
        File shm = new File(work, "screen"), ts = new File(work, "t.sock"), cs = new File(work, "c.sock"), ls = new File(work, "l.sock");
        if (!new File(work, "made").exists()) {
            // empty ext4 disks; Android fills them on first start
            for (Object[] d : new Object[][]{{"empty-data.bin", data}, {"empty-cache.bin", cache}})
                try (InputStream in = new java.util.zip.GZIPInputStream(c.getAssets().open((String) d[0]))) { Installer.sparse(in, (File) d[1], null); }
            new File(work, "made").createNewFile();
        }
        byte[] egl;
        try (InputStream in = c.getAssets().open("guest-egl.bin")) { egl = Ramdisk.readAll(in); }
        Ramdisk.build(new File(images, "ramdisk.img"), rd, model, egl);

        SimpleDateFormat df = new SimpleDateFormat("MMddHHmmyyyy.ss", Locale.US);
        df.setTimeZone(TimeZone.getTimeZone("GMT"));
        String size = "width=" + model.w, size2 = "height=" + model.h;
        List<String> a = new ArrayList<>(List.of(c.getApplicationInfo().nativeLibraryDir + "/libqemu.so",
                "-M", "virt,android=on,gic-version=2", "-cpu", "cortex-a57", "-smp", String.valueOf(Math.min(4, Runtime.getRuntime().availableProcessors())),
                "-m", "2048", "-accel", "tcg,thread=multi,tb-size=384", "-nodefaults", "-no-reboot", "-display", "none",
                "-global", "goldfish_fb." + size, "-global", "goldfish_fb." + size2, "-global", "goldfish_fb.shm=" + shm,
                "-global", "goldfish-events." + size, "-global", "goldfish-events." + size2, "-global", "goldfish-events.chardev=touch",
                "-chardev", "socket,id=touch,server=on,wait=off,path=" + ts,
                "-chardev", "socket,id=ctl,server=on,wait=off,path=" + cs, "-mon", "chardev=ctl,mode=readline",
                "-global", "goldfish_pipe.link=link", "-chardev", "socket,id=link,server=on,wait=off,path=" + ls,
                "-device", "virtio-net-device,netdev=pxnet,mac=52:54:00:12:34:56",
                "-serial", "file:" + new File(work, "boot.log"),
                "-kernel", new File(images, "kernel-ranchu").getPath(), "-initrd", rd.getPath(),
                "-append", "console=ttyAMA0,38400 androidboot.hardware=ranchu androidboot.console=ttyAMA0 qemu=1 qemu.gles=0"
                        + " androidboot.selinux=permissive qemu.sf.lcd_density=" + model.dpi + " android.qemud=1 android.bootanim=0 pxtime=" + df.format(new Date())));
        // the last disk becomes vda
        disk(a, "data", data, false);
        disk(a, "cache", cache, false);
        disk(a, "sys", new File(images, "system.img"), true);
        // Android 7's init waits only one second for its device files. If the phone was busy just then, start over.
        for (int tries = 1; ; tries++) {
            launch(c, a, shm, ts, cs, ls);
            if (devicesInTime(new File(work, "boot.log"))) break;
            if (link != null) link.close();
            process.destroyForcibly().waitFor();
            if (tries == 4) throw new IOException(c.getString(R.string.too_slow));
        }
        started = true;
        if (stopped) process.destroy(); else if (paused) command("stop");
    }

    private boolean devicesInTime(File log) throws IOException, InterruptedException {
        for (int i = 0; i < 600 && !stopped; i++) {
            String s = log.exists() ? new String(Files.readAllBytes(log.toPath()), StandardCharsets.ISO_8859_1) : "";
            if (s.contains("Timed out waiting for /dev/.coldboot_done")) return false;
            if (s.contains("Waiting for /dev/.coldboot_done took")) return true;
            if (!process.isAlive()) throw new IOException(log());
            Thread.sleep(200);
        }
        return true;
    }

    private void launch(Context c, List<String> a, File shm, File ts, File cs, File ls) throws IOException, InterruptedException {
        for (File f : new File[]{shm, ts, cs, ls, new File(work, "boot.log")}) f.delete();
        ProcessBuilder b = new ProcessBuilder(a).redirectErrorStream(true).redirectOutput(new File(work, "engine.log"));
        b.environment().put("TMPDIR", c.getCacheDir().getPath());
        process = b.start();
        touch = connect(ts);
        control = connect(cs);
        link = new Link(c, connect(ls), listener);
        if (paused) link.pause(true);
        touchOut = touch.getOutputStream();
        controlOut = control.getOutputStream();
        InputStream drain = control.getInputStream();
        Thread t = new Thread(() -> { byte[] x = new byte[4096]; try { while (drain.read(x) > 0) { } } catch (IOException ignored) { } }, "monitor");
        t.setDaemon(true);
        t.start();
        try (RandomAccessFile f = new RandomAccessFile(shm, "r")) {
            map = f.getChannel().map(FileChannel.MapMode.READ_ONLY, 0, HEADER + model.w * model.h * 2L).order(ByteOrder.LITTLE_ENDIAN);
        }
        if (map.getInt(0) != MAGIC) throw new IOException("no screen");
    }

    private static void disk(List<String> a, String id, File f, boolean ro) {
        a.add("-drive");
        a.add("if=none,format=raw,id=" + id + ",file=" + f + (ro ? ",read-only=on" : ""));
        a.add("-device");
        a.add("virtio-blk-device,drive=" + id);
    }

    private LocalSocket connect(File f) throws IOException, InterruptedException {
        for (int i = 0; ; i++) {
            if (!process.isAlive()) throw new IOException(log());
            LocalSocket s = new LocalSocket();
            try { s.connect(new LocalSocketAddress(f.getPath(), LocalSocketAddress.Namespace.FILESYSTEM)); return s; }
            catch (IOException e) { s.close(); if (i > 100) throw e; Thread.sleep(100); }
        }
    }

    /** The end of the engine's own messages, for error dialogs. */
    String log() {
        try {
            String s = new String(Files.readAllBytes(new File(work, "engine.log").toPath()), StandardCharsets.UTF_8).trim();
            return s.isEmpty() ? "engine stopped" : s.substring(Math.max(0, s.length() - 400));
        } catch (IOException e) { return "engine stopped"; }
    }

    boolean alive() { return process != null && process.isAlive(); }

    /** Copies the newest frame; false when nothing changed or a frame is being written right now. */
    boolean frame(ByteBuffer to) {
        ByteBuffer m = map;
        if (m == null) return false;
        int s = m.getInt(16);
        if (s == seq || (s & 1) != 0 || s == 0) return false;
        ByteBuffer src = m.duplicate();
        src.position(HEADER);
        to.clear();
        to.put(src);
        to.flip();
        if (m.getInt(16) != s) return false;
        seq = s;
        return true;
    }

    /* touch packets: kind, slot, a (16 bit), b (16 bit), 2 spare bytes */
    void down(int slot, int x, int y) { packet(1, slot, x, y); }
    void move(int slot, int x, int y) { packet(2, slot, x, y); }
    void up(int slot) { packet(3, slot, 0, 0); }
    void key(int code, boolean down) { packet(4, 0, code, down ? 1 : 0); }
    void sync() { packet(5, 0, 0, 0); }

    private void packet(int kind, int slot, int a, int b) {
        byte[] p = {(byte) kind, (byte) slot, (byte) a, (byte) (a >> 8), (byte) b, (byte) (b >> 8), 0, 0};
        send(() -> { if (touchOut != null) touchOut.write(p); });
    }

    private interface Io { void run() throws IOException; }

    private void send(Io io) {
        if (!out.isShutdown()) out.execute(() -> { try { io.run(); } catch (IOException ignored) { } });
    }

    private void command(String s) {
        send(() -> { if (controlOut != null) { controlOut.write((s + "\n").getBytes(StandardCharsets.US_ASCII)); controlOut.flush(); } });
    }

    /** A paused guest uses no processor time, so Android leaves it alone while the app is in the background. */
    void pause(boolean p) {
        if (paused == p) return;
        paused = p;
        Link l = link;
        if (l != null) l.pause(p);
        command(p ? "stop" : "cont");
    }

    void stop() {
        stopped = true;
        Link l = link;
        if (l != null) l.close();
        command("quit");
        Process p = process;
        out.shutdown();
        if (p != null) new Thread(() -> {
            try { if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) p.destroy(); } catch (InterruptedException ignored) { }
        }).start();
    }
}
