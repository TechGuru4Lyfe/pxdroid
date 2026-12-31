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

/**
 * Starts QEMU with the virtual Pixel board and talks to it by sockets. Android 7.1's picture comes by shared memory,
 * that of later versions from Gl.
 */
final class Engine {
    static final int KEY_VOLUME_DOWN = 114, KEY_VOLUME_UP = 115, KEY_POWER = 116, KEY_BACK = 158;
    /** on Android 10 and 11 positions on the touch screen run from 0 to this, on older ones they are pixels */
    private static final int VIRTIO_MAX = 0x7fff;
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
    private boolean gl;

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
        SimpleDateFormat df = new SimpleDateFormat("MMddHHmmyyyy.ss", Locale.US);
        df.setTimeZone(TimeZone.getTimeZone("GMT"));
        String size = "width=" + model.w, size2 = "height=" + model.h, date = " pxtime=" + df.format(new Date());
        int api = model.image.api, cores = Runtime.getRuntime().availableProcessors();
        if (model.image.gl()) cores = Math.max(2, Math.min(6, cores - 2)); else cores = Math.min(4, cores);
        String board = "virt,android=on,gic-version=2" + (model.image.gl() ? ",dtb-randomness=off" : ""), vendor = "/dev/block/platform/a003%s.virtio_mmio/by-name/%s|ro|wait";
        // early mounts of Android 8.0 and 9, by the disks' places on the board
        if (api == 26) board += ",android-fstab=system|" + String.format(vendor, "600", "system") + ";vendor|" + String.format(vendor, "c00", "vendor")
                + ";odm|" + String.format(vendor, "e00", "odm");
        if (api == 28) board += ",android-fstab=vendor|" + String.format(vendor, "e00", "vendor") + ";odm|" + String.format(vendor, "a00", "odm");
        List<String> a = new ArrayList<>(List.of(c.getApplicationInfo().nativeLibraryDir + "/libqemu.so",
                "-M", board, "-cpu", model.image.gl() ? "cortex-a76" : "cortex-a57", "-smp", String.valueOf(cores), "-m", api >= 28 ? "2560" : "2048",
                "-accel", "tcg,thread=multi,tb-size=" + (model.image.gl() ? 512 : 384), "-nodefaults", "-no-reboot", "-display", "none",
                "-global", "goldfish_fb." + size, "-global", "goldfish_fb." + size2,
                "-global", "goldfish-events." + size, "-global", "goldfish-events." + size2, "-global", "goldfish-events.chardev=touch",
                "-chardev", "socket,id=touch,server=on,wait=off,path=" + ts,
                "-chardev", "socket,id=ctl,server=on,wait=off,path=" + cs, "-mon", "chardev=ctl,mode=readline",
                "-global", "goldfish_pipe.link=link", "-chardev", "socket,id=link,server=on,wait=off,path=" + ls,
                "-serial", "file:" + new File(work, "boot.log"),
                "-kernel", new File(images, "kernel-ranchu").getPath()));
        String line = "console=ttyAMA0,38400 androidboot.hardware=ranchu androidboot.console=ttyAMA0 qemu=1 android.qemud=1"
                + " androidboot.selinux=permissive qemu.sf.lcd_density=" + model.dpi + " android.bootanim=0" + date;
        if (model.image.gl()) {
            File gs = new File(work, "g.sock"), px = new File(work, "px.img");
            PxDisk.build(c, px, model);
            if (api != 28) Ramdisk.build(new File(images, "ramdisk.img"), rd, model.image);
            boolean ok;
            try { ok = Gl.start(gs.getPath(), model.w, model.h, model.dpi, 60); } catch (LinkageError e) { ok = false; }
            if (!ok) throw new IOException(c.getString(R.string.no_gl));
            gl = true;
            a.addAll(List.of("-global", "goldfish_pipe.version=2", "-global", "goldfish_pipe.renderer=" + gs, "-global",
                    "goldfish_pipe.props=qemu.sf.lcd_density=" + model.dpi + ";qemu.timezone=" + TimeZone.getDefault().getID()));
            // The kernel's defenses against spying processors empty the emulated page tables on every system call. That
            // makes Android several times slower and protects nothing here.
            line += " nokaslr kpti=0" + (api >= 28 ? " mitigations=off ssbd=force-off" : "");
            line += " quiet audit=0 qemu.gles=1 qemu.opengles.version=196608 qemu.hw.mainkeys=0 androidboot.serialno=PXDROID";
            // Android finds its disks by their order and their place on the board; the last one becomes vda
            if (api == 26) disk(a, "px", px, true);
            if (api <= 28) disk(a, "vendor", new File(images, "vendor.img"), true);
            disk(a, "data", data, false);
            if (api == 26) disk(a, "cache", cache, false); else disk(a, "px", px, api == 28);
            if (api == 28) line += " skip_initramfs rootwait ro init=/init root=/dev/vda1";
            if (api >= 29) {
                line += " androidboot.boot_devices=a003a00.virtio_mmio,a003c00.virtio_mmio androidboot.qemu.gltransport.name=pipe";
                a.addAll(List.of("-global", "virtio-mmio.force-legacy=false", "-global", "goldfish-events.virtio=on"));
            }
            if (api == 28) rd = new File(images, "ramdisk.img");
        } else {
            byte[] egl;
            try (InputStream in = c.getAssets().open("guest-egl.bin")) { egl = Ramdisk.readAll(in); }
            Ramdisk.build(new File(images, "ramdisk.img"), rd, model, egl);
            a.addAll(List.of("-global", "goldfish_fb.shm=" + shm));
            line += " qemu.gles=0";
            disk(a, "data", data, false);
            disk(a, "cache", cache, false);
        }
        disk(a, "sys", new File(images, "system.img"), true);
        // everything else comes behind the disks, or their places would change
        a.addAll(List.of("-device", "virtio-net-device,netdev=pxnet,mac=52:54:00:12:34:56"));
        if (model.image.gl()) a.addAll(List.of("-device", "virtio-rng-device"));
        if (api >= 29) a.addAll(List.of("-device", "goldfish-address-space", "-device", "virtio-multitouch-device", "-device", "virtio-keyboard-device",
                "-audiodev", "none,id=snd,out.frequency=44100,out.channels=2,out.format=s16,in.frequency=8000,in.channels=1,in.format=s16",
                "-device", "intel-hda", "-device", "hda-duplex,audiodev=snd,mixer=off"));
        a.addAll(List.of("-initrd", rd.getPath(), "-append", line));
        // Android 7's init waits only one second for its device files. If the phone was busy just then, start over.
        for (int tries = 1; ; tries++) {
            launch(c, a, shm, ts, cs, ls);
            if (model.image.gl() || devicesInTime(new File(work, "boot.log"))) break;
            if (link != null) link.close();
            process.destroyForcibly().waitFor();
            if (tries == 4) throw new IOException(c.getString(R.string.too_slow));
        }
        started = true;
        if (stopped) stop(); else if (paused) command("stop");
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
        if (model.image.gl()) return;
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

    /* touch packets: kind, slot, a (16 bit), b (16 bit), 2 spare bytes; x and y run from 0 to 1 */
    void down(int slot, float x, float y) { packet(1, slot, at(x, model.w), at(y, model.h)); }
    void move(int slot, float x, float y) { packet(2, slot, at(x, model.w), at(y, model.h)); }
    void up(int slot) { packet(3, slot, 0, 0); }
    void key(int code, boolean down) { packet(4, 0, code, down ? 1 : 0); }
    void sync() { packet(5, 0, 0, 0); }

    private int at(float v, int size) {
        int max = model.image.api >= 29 ? VIRTIO_MAX : size - 1;
        return Math.max(0, Math.min(max, Math.round(v * max)));
    }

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
        new Thread(() -> {
            try { if (p != null && !p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly().waitFor(); } catch (InterruptedException ignored) { }
            synchronized (this) { if (gl) Gl.stop(); gl = false; }
        }, "stop").start();
    }
}
