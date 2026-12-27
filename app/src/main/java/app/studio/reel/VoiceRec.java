package app.studio.reel;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.UUID;

/** Records the person's own voice for one scene. Recordings stay inside the app (never uploaded). */
final class VoiceRec {
    static final int MAX_SECONDS = 40;

    interface Done { void on(String file, double seconds, String problem); }

    private static final int RATE = AudioTools.SR;
    private volatile boolean stop, drop;

    static File file(Context c, String name) { return new File(new File(c.getFilesDir(), "voice"), name); }

    static boolean has(Context c, String name) { return name != null && !name.isEmpty() && file(c, name).length() > RATE / 5; }

    static double seconds(Context c, String name) { return file(c, name).length() / 2.0 / RATE; }

    /** Starts listening. `done` is called from the recording thread, once, unless cancelled. */
    @SuppressWarnings("MissingPermission")
    void start(Context c, Done done) throws Exception {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) throw new Exception("The microphone is not available.");
        final AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 2, 16384));
        if (r.getState() != AudioRecord.STATE_INITIALIZED) { r.release(); throw new Exception("The microphone is busy in another app."); }
        r.startRecording();
        if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) { r.release(); throw new Exception("The microphone is busy in another app."); }
        new Thread(() -> {
            ByteArrayOutputStream out = new ByteArrayOutputStream(RATE * 12);
            byte[] b = new byte[4096];
            boolean broke = false;
            try {
                while (!stop && out.size() < MAX_SECONDS * RATE * 2) {
                    int n = r.read(b, 0, b.length);
                    if (n < 0) { broke = true; break; }
                    out.write(b, 0, n);
                }
            } finally {
                try { r.stop(); } catch (Exception ignored) { }
                r.release();
            }
            if (drop) return;
            byte[] d = out.toByteArray();
            // the tap on Stop is heard too: leave out the last moment
            int len = Math.max(0, d.length - (stop ? RATE / 8 * 2 : 0)) & ~1;
            int peak = 0;
            for (int i = 0; i + 1 < len; i += 2) peak = Math.max(peak, Math.abs((short) ((d[i] & 255) | (d[i + 1] << 8))));
            if (len < RATE) { done.on("", 0, broke ? "The microphone stopped working. Try again." : "Too short — read the whole scene, then tap Stop."); return; }
            if (peak < 300) { done.on("", 0, "Nothing was heard. Check that the microphone isn't blocked or covered."); return; }
            String name = UUID.randomUUID().toString().replace("-", "") + ".pcm";
            File f = file(c, name);
            f.getParentFile().mkdirs();
            try (OutputStream o = new BufferedOutputStream(new FileOutputStream(f))) {
                o.write(d, 0, len);
            } catch (Exception e) {
                f.delete();
                done.on("", 0, "The recording could not be saved: " + e.getMessage());
                return;
            }
            done.on(name, len / 2.0 / RATE, "");
        }, "voice-rec").start();
    }

    void stop() { stop = true; }

    void cancel() { drop = true; stop = true; }

    static Tts.Pcm load(Context c, String name) throws Exception {
        File f = file(c, name);
        byte[] d = new byte[(int) f.length()];
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
            int at = 0, n;
            while (at < d.length && (n = in.read(d, at, d.length - at)) > 0) at += n;
        }
        short[] s = new short[d.length / 2];
        ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
        return new Tts.Pcm(s, RATE);
    }

    /** Deletes recordings that no saved video uses any more (after a few days, so work in progress is safe). */
    static void clean(Context c) {
        File[] fs = new File(c.getFilesDir(), "voice").listFiles();
        if (fs == null || fs.length == 0) return;
        String used = Prefs.s(c, Prefs.HISTORY, "");
        long old = System.currentTimeMillis() - 7L * 24 * 3600 * 1000;
        for (File f : fs) if (f.lastModified() < old && !used.contains(f.getName())) f.delete();
    }
}
