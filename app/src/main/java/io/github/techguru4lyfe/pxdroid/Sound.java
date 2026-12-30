package io.github.techguru4lyfe.pxdroid;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;

/** Speaker (44100 Hz stereo) and microphone (8000 Hz mono), the formats of the guest's sound device. */
final class Sound {
    private final Context context;
    private final Link link;
    private AudioTrack track;
    private long lastPcm;
    private boolean wanted, paused, closed;
    private Thread mic;

    Sound(Context c, Link l) { context = c; link = l; }

    /** Never blocks: what does not fit is dropped, or the engine would have to wait. */
    synchronized void play(byte[] d, int n) {
        if (paused || closed) return;
        if (track == null) {
            int min = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(44100).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(Math.max(min, 176400 / 5)).build();
            if (track.getState() != AudioTrack.STATE_INITIALIZED) { track.release(); track = null; return; }
        }
        long now = System.nanoTime();
        if (now - lastPcm > 300_000_000L) {
            // a new sound: begin with a tenth of a second of silence as a cushion against stutter
            track.pause();
            track.flush();
            track.write(new byte[17640], 0, 17640, AudioTrack.WRITE_NON_BLOCKING);
            track.play();
        }
        lastPcm = now;
        track.write(d, 0, n & ~3, AudioTrack.WRITE_NON_BLOCKING);
    }

    synchronized void record(boolean on) { wanted = on; update(); }

    synchronized void retry() { update(); }

    synchronized void pause(boolean p) {
        paused = p;
        if (p && track != null) { track.pause(); track.flush(); lastPcm = 0; }
        update();
    }

    private void update() {
        boolean on = wanted && !paused && !closed;
        if (!on) { if (mic != null) mic.interrupt(); mic = null; return; }
        if (mic != null) return;
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { link.needs(Manifest.permission.RECORD_AUDIO); return; }
        mic = new Thread(this::listen, "microphone");
        mic.start();
    }

    @SuppressLint("MissingPermission") private void listen() {
        AudioRecord r = null;
        try {
            int min = AudioRecord.getMinBufferSize(8000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            r = new AudioRecord(MediaRecorder.AudioSource.MIC, 8000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 3200));
            if (r.getState() != AudioRecord.STATE_INITIALIZED) return;
            r.startRecording();
            byte[] b = new byte[640];
            while (!Thread.currentThread().isInterrupted()) {
                int n = r.read(b, 0, b.length);
                if (n < 0) return;
                if (n > 0) link.mic(b, n);
            }
        } catch (RuntimeException ignored) {        // taken by another app: the guest hears silence
        } finally { if (r != null) r.release(); }
    }

    synchronized void close() {
        closed = true;
        update();
        if (track != null) track.release();
        track = null;
    }
}
