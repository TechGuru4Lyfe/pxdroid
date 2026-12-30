package io.github.techguru4lyfe.pxdroid;

import android.net.LocalSocket;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** The engine's second socket: sound, microphone, camera, calls and messages. Format: engine side hw/misc/pxdroid.h. */
final class Link {
    interface Listener {
        void dialed(String number);
        void message(String number, String text);
        void needs(String permission);
    }

    private static final int PCM = 1, MIC = 2, CAM_START = 3, CAM_STOP = 4, DIAL = 5, CALL = 6, SMS = 7;
    private static final int IN_CALL = 1, IN_SMS = 2, IN_MIC = 3, IN_CAM = 4, IN_HANGUP = 5;

    private final LocalSocket socket;
    private final OutputStream out;
    private final Sound sound;
    private final Cam cam;
    private final Listener listener;
    private volatile boolean closed;

    Link(android.content.Context c, LocalSocket s, Listener l) throws IOException {
        socket = s;
        out = s.getOutputStream();
        listener = l;
        sound = new Sound(c, this);
        cam = new Cam(c, this);
        Thread t = new Thread(this::read, "link");
        t.setDaemon(true);
        t.start();
    }

    private void read() {
        try {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            byte[] h = new byte[8], d = new byte[1 << 16];
            ByteBuffer hb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            while (!closed) {
                in.readFully(h);
                int type = hb.getInt(0), n = hb.getInt(4);
                if (n < 0 || n > 1 << 24) return;
                if (n > d.length) d = new byte[n];
                in.readFully(d, 0, n);
                switch (type) {
                    case PCM: sound.play(d, n); break;
                    case MIC: sound.record(n > 0 && d[0] != 0); break;
                    case CAM_START:
                        if (n >= 6) cam.start(d[0] == 1, (d[2] & 255) | (d[3] & 255) << 8, (d[4] & 255) | (d[5] & 255) << 8);
                        break;
                    case CAM_STOP: cam.stop(); break;
                    case DIAL: listener.dialed(new String(d, 0, n, StandardCharsets.UTF_8)); break;
                    case SMS: sms(d, n); break;
                    case CALL: default: break;
                }
            }
        } catch (IOException ignored) {
        } finally { close(); }
    }

    /** Android itself sends service messages to short numbers (voicemail setup and the like); those are not the user's. */
    private void sms(byte[] d, int n) {
        int z = 0;
        while (z < n && d[z] != 0) z++;
        if (z >= n) return;
        String number = new String(d, 0, z, StandardCharsets.UTF_8), text = new String(d, z + 1, n - z - 1, StandardCharsets.UTF_8);
        for (int i = 0; i < text.length(); i++) { char c = text.charAt(i); if (c < 32 && c != '\n' && c != '\r' && c != '\t') return; }
        if (text.startsWith("STATUS:") || text.startsWith("Activate:") || text.startsWith("//VVM")) return;
        listener.message(number, text);
    }

    void needs(String permission) { listener.needs(permission); }

    void permissionsChanged() { sound.retry(); cam.retry(); }

    void call(String number) { sendText(IN_CALL, number); }
    void hangUp() { send(IN_HANGUP, new byte[0], 0); }
    void sms(String number, String text) { sendText(IN_SMS, number + "\0" + text); }
    void mic(byte[] d, int n) { send(IN_MIC, d, n); }
    void picture(byte[] d) { send(IN_CAM, d, d.length); }

    private void sendText(int type, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        new Thread(() -> send(type, b, b.length)).start();      // sockets are not for the main thread
    }

    private void send(int type, byte[] d, int n) {
        ByteBuffer h = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(type).putInt(n);
        synchronized (out) {
            if (closed) return;
            try { out.write(h.array()); out.write(d, 0, n); } catch (IOException e) { closed = true; }
        }
    }

    /** The guest is stopped while the app is in the background: let go of microphone and camera, too. */
    void pause(boolean p) { sound.pause(p); cam.pause(p); }

    void close() {
        closed = true;
        sound.close();
        cam.close();
        try { socket.close(); } catch (IOException ignored) { }
    }
}
