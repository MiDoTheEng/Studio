package app.studio.desktop;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Video in and out through FFmpeg, which ships inside the Windows app (next to Studio's own files). It does on
 * Windows what MediaCodec does on the phone: frames go in as raw pictures and come out as an H.264 MP4, and a
 * background clip comes back as raw pictures already cut to the frame.
 */
final class Ffmpeg {
    private Ffmpeg() {}

    private static String exe;

    /** ffmpeg.exe next to the app, else the one on the PATH. */
    static synchronized String exe() {
        if (exe != null) return exe;
        List<File> dirs = new ArrayList<>();
        try {
            File jar = new File(Ffmpeg.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            dirs.add(jar.isFile() ? jar.getParentFile() : jar);
        } catch (Exception ignored) { }
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath != null) dirs.add(new File(new File(appPath).getParentFile(), "app"));
        dirs.add(new File(System.getProperty("user.dir")));
        for (File d : dirs) {
            if (d == null) continue;
            for (String n : new String[]{"ffmpeg.exe", "ffmpeg"}) {
                File f = new File(d, n);
                if (f.isFile()) return exe = f.getAbsolutePath();
            }
        }
        return exe = "ffmpeg";
    }

    private static Process start(List<String> args) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(exe());
        cmd.add("-hide_banner");
        cmd.add("-loglevel");
        cmd.add("error");
        cmd.addAll(args);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        try {
            return pb.start();
        } catch (IOException e) {
            throw new IOException("FFmpeg مش موجود جنب البرنامج. نزّل Studio من جديد.", e);
        }
    }

    /** Collects what FFmpeg says, so the pipe never fills up (and so an error can be shown). */
    private static ByteArrayOutputStream drain(InputStream in) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        Thread t = new Thread(() -> {
            byte[] buf = new byte[4096];
            int k;
            try { while ((k = in.read(buf)) > 0) synchronized (b) { if (b.size() < 20000) b.write(buf, 0, k); } }
            catch (IOException ignored) { }
        }, "ffmpeg-log");
        t.setDaemon(true);
        t.start();
        return b;
    }

    // ================================================================== writing

    /** A silent 1080p (or any size) H.264 MP4, one frame at a time. */
    static final class Writer {
        final int width, height;
        private final Process p;
        private final OutputStream out;
        private final ByteArrayOutputStream log;
        private final File file;

        Writer(File file, int width, int height, int fps) throws IOException {
            this.file = file;
            this.width = width;
            this.height = height;
            p = start(Arrays.asList("-y", "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", width + "x" + height, "-r", String.valueOf(fps),
                    "-i", "-", "-an", "-c:v", "libx264", "-preset", "fast", "-crf", "18", "-pix_fmt", "yuv420p",
                    "-movflags", "+faststart", file.getAbsolutePath()));
            out = new java.io.BufferedOutputStream(p.getOutputStream(), 1 << 20);
            log = drain(p.getErrorStream());
            drain(p.getInputStream());
        }

        private byte[] bytes;

        /** frame: TYPE_INT_RGB (or ARGB) at this writer's size. */
        void frame(BufferedImage frame) throws IOException {
            int[] px = ((java.awt.image.DataBufferInt) frame.getRaster().getDataBuffer()).getData();
            if (bytes == null) bytes = new byte[px.length * 3];
            byte[] d = bytes;
            for (int i = 0, j = 0; i < px.length; i++) {
                int p = px[i];
                d[j++] = (byte) p;
                d[j++] = (byte) (p >> 8);
                d[j++] = (byte) (p >> 16);
            }
            try {
                out.write(d);
            } catch (IOException e) {
                throw new IOException("FFmpeg وقف: " + log(), e);
            }
        }

        void finish() throws Exception {
            out.close();
            int code = p.waitFor();
            if (code != 0 || !file.isFile() || file.length() == 0) throw new Exception("FFmpeg ماقدرش يكمّل: " + log());
        }

        void cancel() {
            try { out.close(); } catch (Exception ignored) { }
            p.destroyForcibly();
            file.delete();
        }

        private String log() { synchronized (log) { return log.toString().trim(); } }
    }

    // ================================================================== reading a background clip

    /** How long a clip is, in seconds (0 when unknown). */
    static float duration(File clip) {
        try {
            Process p = new ProcessBuilder(exe(), "-hide_banner", "-i", clip.getAbsolutePath()).redirectErrorStream(true).start();
            String out;
            try (InputStream in = p.getInputStream()) { out = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8); }
            p.waitFor();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("Duration: (\\d+):(\\d+):(\\d+(?:\\.\\d+)?)").matcher(out);
            if (m.find()) return Integer.parseInt(m.group(1)) * 3600 + Integer.parseInt(m.group(2)) * 60 + Float.parseFloat(m.group(3));
        } catch (Exception ignored) { }
        return 0;
    }

    /**
     * The frames of a clip, already scaled and cut to fill w × h, at the video's frame rate, asked for in time
     * order (as the video is made). A clip shorter than the quote starts over. A jump in time re-opens the clip there.
     */
    static final class Frames {
        final int w, h, fps;
        private final File clip;
        private final float dur;
        private Process p;
        private InputStream in;
        private float openedAt;          // the time (seconds) the current reading started at
        private int index = -1;          // frames read since then
        private final BufferedImage frame;
        private final byte[] buf;

        Frames(File clip, int w, int h, int fps) {
            this.clip = clip;
            this.w = w;
            this.h = h;
            this.fps = fps;
            this.dur = duration(clip);
            frame = new BufferedImage(w, h, BufferedImage.TYPE_3BYTE_BGR);
            buf = ((DataBufferByte) frame.getRaster().getDataBuffer()).getData();
        }

        private void open(float t) throws IOException {
            close();
            float inClip = dur > 0.5f ? t % dur : 0;
            List<String> a = new ArrayList<>();
            if (inClip > 0.05f) { a.add("-ss"); a.add(String.format(java.util.Locale.ROOT, "%.3f", inClip)); }
            a.addAll(Arrays.asList("-stream_loop", "-1", "-i", clip.getAbsolutePath(), "-an",
                    "-vf", filter(w, h) + ",fps=" + fps, "-f", "rawvideo", "-pix_fmt", "bgr24", "-"));
            p = start(a);
            drain(p.getErrorStream());
            in = new java.io.BufferedInputStream(p.getInputStream(), 1 << 20);
            openedAt = t;
            index = -1;
        }

        private float now() { return openedAt + index / (float) fps; }

        /** The frame at t seconds (the picture is reused: draw it before asking for the next one). */
        BufferedImage at(float t) {
            try {
                if (p == null || t < now() - 0.5f / fps || t > now() + 3f) open(t);
                int tries = 0;
                while (index < 0 || now() < t - 0.5f / fps) {
                    int got = 0;
                    while (got < buf.length) {
                        int k = in.read(buf, got, buf.length - got);
                        if (k < 0) {
                            if (++tries > 2) return index >= 0 ? frame : null;   // the clip can't be read
                            open(0);
                            got = 0;
                            continue;
                        }
                        got += k;
                    }
                    index++;
                }
                return frame;
            } catch (IOException e) {
                return index >= 0 ? frame : null;
            }
        }

        void close() {
            if (p != null) p.destroyForcibly();
            p = null;
            in = null;
        }
    }

    private static String filter(int w, int h) {
        return "scale=" + w + ":" + h + ":force_original_aspect_ratio=increase:flags=bicubic,crop=" + w + ":" + h;
    }

    /** One frame of a clip, filling w × h (for the colour check). */
    static BufferedImage still(File clip, float t, int w, int h) {
        try {
            Process p = start(Arrays.asList("-ss", String.valueOf(t), "-i", clip.getAbsolutePath(), "-frames:v", "1", "-an",
                    "-vf", filter(w, h), "-f", "rawvideo", "-pix_fmt", "bgr24", "-"));
            drain(p.getErrorStream());
            BufferedImage f = new BufferedImage(w, h, BufferedImage.TYPE_3BYTE_BGR);
            byte[] buf = ((DataBufferByte) f.getRaster().getDataBuffer()).getData();
            int got = 0;
            try (InputStream in = p.getInputStream()) {
                while (got < buf.length) {
                    int k = in.read(buf, got, buf.length - got);
                    if (k < 0) break;
                    got += k;
                }
            }
            p.waitFor();
            return got == buf.length ? f : null;
        } catch (Exception e) {
            return null;
        }
    }
}
