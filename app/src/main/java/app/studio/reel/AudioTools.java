package app.studio.reel;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;

/** Audio helpers: resample, trim, find pauses inside a clip, generate ambience and transition sounds, encode AAC. */
final class AudioTools {
    static final int SR = 44100;

    private AudioTools() {}

    static float[] toFloat(Tts.Pcm p) {
        short[] in = p.s;
        if (p.rate == SR) {
            float[] o = new float[in.length];
            for (int i = 0; i < in.length; i++) o[i] = in[i] / 32768f;
            return o;
        }
        int n = (int) ((long) in.length * SR / p.rate);
        float[] o = new float[n];
        double step = (double) p.rate / SR;
        for (int i = 0; i < n; i++) {
            double x = i * step;
            int k = (int) x;
            double fr = x - k;
            float a = k < in.length ? in[k] : 0, b = k + 1 < in.length ? in[k + 1] : a;
            o[i] = (float) ((a + (b - a) * fr) / 32768.0);
        }
        return o;
    }

    private static float[] windowRms(float[] x, int win) {
        int n = x.length / win;
        float[] r = new float[Math.max(1, n)];
        for (int w = 0; w < n; w++) {
            double s = 0;
            for (int i = w * win; i < (w + 1) * win; i++) s += x[i] * x[i];
            r[w] = (float) Math.sqrt(s / win);
        }
        return r;
    }

    private static float percentile(float[] v, double p) {
        float[] c = v.clone();
        Arrays.sort(c);
        return c[Math.min(c.length - 1, (int) (p * c.length))];
    }

    /** Cuts silence at both ends (keeps a short natural margin). */
    static float[] trim(float[] x) {
        int win = SR / 100;   // 10 ms
        float[] r = windowRms(x, win);
        float thr = Math.max(0.004f, percentile(r, 0.9) * 0.06f);
        int a = 0, b = r.length - 1;
        while (a < r.length && r[a] < thr) a++;
        while (b > a && r[b] < thr) b--;
        int start = Math.max(0, (a - 4) * win);
        int end = Math.min(x.length, (b + 9) * win);
        if (end - start < SR / 5) return x;
        return Arrays.copyOfRange(x, start, end);
    }

    /** Same loudness for every clip, so the intro, verses and meaning sound like one recording. */
    static void normalize(float[] x) {
        double s = 0;
        int n = 0;
        float peak = 0;
        for (float v : x) {
            float a = Math.abs(v);
            if (a > 0.01f) { s += v * v; n++; }
            if (a > peak) peak = a;
        }
        if (n == 0 || peak == 0) return;
        float rms = (float) Math.sqrt(s / n);
        float g = Math.min(0.12f / rms, 0.95f / peak);
        for (int i = 0; i < x.length; i++) x[i] *= g;
    }

    /**
     * Moves a phrase boundary to the nearest natural pause.
     * @param ratio expected position (0..1) of the boundary inside the clip, from the phrase lengths
     * @param range how far (as a fraction of the clip) the boundary may move
     * @return the boundary as a sample index
     */
    static int snapToPause(float[] x, double ratio, double range) {
        int win = SR / 50;   // 20 ms
        float[] r = windowRms(x, win);
        int n = r.length;
        int fallback = (int) (x.length * ratio);
        if (n < 10) return fallback;
        float thr = Math.max(0.003f, percentile(r, 0.85) * 0.12f);
        int best = -1;
        double bestScore = -1;
        int i = 0;
        while (i < n) {
            if (r[i] < thr) {
                int j = i;
                while (j < n && r[j] < thr) j++;
                int len = j - i;
                double center = (i + j) / 2.0 / n;
                double dist = Math.abs(center - ratio);
                if (len >= 3 && dist <= range && center > 0.05 && center < 0.97) {
                    double score = len * (1.0 - Math.min(0.9, dist / range * 0.85));
                    if (score > bestScore) { bestScore = score; best = (i + j) / 2; }
                }
                i = j;
            } else i++;
        }
        return best < 0 ? fallback : best * win;
    }

    /** A soft rising "swoosh" (filtered noise) mixed in at a scene change, so cuts feel designed. Original, generated. */
    /** Air moving past while the camera flies: swells, brightens and settles over `secs`. */
    static void swoosh(float[] mix, int at, double secs, long seed, float level) {
        Random r = new Random(seed);
        int len = (int) (SR * secs);
        double lo = 0, band = 0;
        for (int i = 0; i < len; i++) {
            double w = r.nextDouble() * 2 - 1;
            double u = (double) i / len, env = Math.sin(Math.PI * Math.pow(u, 0.8));
            env *= env;
            double f = 2 * Math.sin(Math.PI * (240 + 900 * env) / SR);   // the pitch of the air follows the speed
            lo += f * band;
            band += f * (w - lo - 0.75 * band);
            int k = at + i;
            if (k >= 0 && k < mix.length) mix[k] += (float) (band * env * level);
        }
    }

    /** A soft two-note chime for a number that appears. */
    static void chime(float[] mix, int at, float level) {
        int len = (int) (SR * 0.9);
        for (int n = 0; n < 2; n++) {
            double f = n == 0 ? 659.26 : 987.77;
            int off = at + (int) (SR * 0.085 * n);
            for (int i = 0; i < len; i++) {
                int k = off + i;
                if (k < 0 || k >= mix.length) continue;
                double t = (double) i / SR, env = Math.min(1, t / 0.006) * Math.exp(-t * 6.5);
                mix[k] += (float) (level * env * (Math.sin(2 * Math.PI * f * t) + 0.22 * Math.sin(4 * Math.PI * f * t) * Math.exp(-t * 9)));
            }
        }
    }

    /** Removes the rumble of a hand-held microphone. */
    static void highPass(float[] x, double hz) {
        double a = 1 / (1 + 2 * Math.PI * hz / SR);
        for (int pass = 0; pass < 2; pass++) {
            double y = 0, last = 0;
            for (int i = 0; i < x.length; i++) { double v = x[i]; y = a * (y + v - last); last = v; x[i] = (float) y; }
        }
    }

    static void whoosh(float[] mix, int at, long seed, float level) {
        Random r = new Random(seed);
        int len = (int) (SR * 0.42);
        double lp = 0;
        for (int i = 0; i < len; i++) {
            int k = at + i - len / 3;
            if (k < 0 || k >= mix.length) continue;
            double u = (double) i / len;
            double env = Math.sin(Math.PI * u);
            env *= env;
            double cut = 0.01 + 0.30 * u * u;
            lp += cut * ((r.nextDouble() * 2 - 1) - lp);
            mix[k] += (float) (lp * env * level * 3.0);
        }
    }

    /** Loudness (0..1) of a signal, one value per 20 ms, quick to rise and slow to fall. Used to lower the music under the voice. */
    static float[] envelope(float[] x) {
        int win = SR / 50;
        int n = x.length / win + 1;
        float[] e = new float[n];
        float prev = 0;
        for (int w = 0; w < n; w++) {
            int a = w * win, b = Math.min(x.length, a + win);
            double s = 0;
            for (int i = a; i < b; i++) s += x[i] * x[i];
            float v = Math.min(1f, (float) Math.sqrt(s / Math.max(1, b - a)) / 0.05f);
            prev = v > prev ? prev + (v - prev) * 0.6f : prev + (v - prev) * 0.1f;
            e[w] = prev;
        }
        return e;
    }

    /**
     * Original background music, generated fresh for every video (so there is never a copyright claim): a soft chord pad,
     * bass, a gentle kick and hat, and a sparse plucked melody, in a random key and tempo. Lowered while the voice speaks.
     */
    static float[] music(int n, long seed, float[] voiceEnv) {
        Random r = new Random(seed);
        double bpm = 74 + r.nextInt(28);
        double beat = 60.0 / bpm * SR;
        double beatSec = 60.0 / bpm;
        boolean minor = r.nextBoolean();
        double[] roots = {55.0, 58.27, 61.74, 65.41, 69.30, 73.42, 82.41};
        double f0 = roots[r.nextInt(roots.length)];
        int[][] prog = minor ? new int[][]{{0, 3}, {8, 4}, {3, 4}, {10, 4}} : new int[][]{{0, 4}, {7, 4}, {9, 3}, {5, 4}};
        int[] scale = minor ? new int[]{0, 3, 5, 7, 10, 12, 15} : new int[]{0, 2, 4, 7, 9, 12, 14};
        int eighths = (int) (n / (beat / 2)) + 2;
        int[] notes = new int[eighths];
        boolean[] play = new boolean[eighths];
        int pos = 3;
        for (int i = 0; i < eighths; i++) {
            play[i] = r.nextDouble() < 0.62;
            pos = Math.max(0, Math.min(scale.length - 1, pos + r.nextInt(5) - 2));
            notes[i] = scale[pos];
        }
        Random nr = new Random(seed + 7);
        float[] o = new float[n];
        double lp = 0, kickPh = 0, peak = 0;
        for (int i = 0; i < n; i++) {
            double bi = i / beat;
            int beatIdx = (int) bi;
            double within = bi - beatIdx;
            double ps = within * beatSec;                       // seconds into this beat
            int[] ch = prog[(beatIdx / 4) % 4];
            double cf = f0 * Math.pow(2, ch[0] / 12.0);
            double t = (double) i / SR;
            double inChord = ((beatIdx % 4) + within) / 4.0;
            double padEnv = Math.pow(Math.sin(Math.PI * inChord), 0.6);
            double pad = (Math.sin(2 * Math.PI * cf * 2 * t)
                    + Math.sin(2 * Math.PI * cf * 2 * Math.pow(2, ch[1] / 12.0) * t)
                    + Math.sin(2 * Math.PI * cf * 2 * 1.4983 * t)) * 0.18 * padEnv;
            double bass = 0, kick = 0, hat = 0;
            if (beatIdx % 2 == 0) {
                bass = Math.sin(2 * Math.PI * cf * t) * Math.exp(-ps * 2.2) * 0.45;
                if (ps < 0.3) {
                    kickPh += 2 * Math.PI * (48 + 90 * Math.exp(-ps * 28)) / SR;
                    kick = Math.sin(kickPh) * Math.exp(-ps * 10) * 0.5;
                } else kickPh = 0;
            } else kickPh = 0;
            double off = ps - beatSec * 0.5;
            if (off >= 0 && off < 0.07) hat = (nr.nextDouble() * 2 - 1) * Math.exp(-off * 70) * 0.10;
            double pluck = 0;
            int e8 = (int) (i / (beat / 2));
            if (e8 < eighths && play[e8]) {
                double ep = (i - e8 * (beat / 2)) / SR;
                double fq = f0 * 4 * Math.pow(2, notes[e8] / 12.0);
                pluck = (Math.sin(2 * Math.PI * fq * t) + 0.3 * Math.sin(4 * Math.PI * fq * t))
                        * Math.exp(-ep * 5.5) * Math.min(1, ep / 0.004) * 0.16;
            }
            lp += 0.35 * (pad + bass + kick + hat + pluck - lp);
            o[i] = (float) lp;
            peak = Math.max(peak, Math.abs(lp));
        }
        int win = SR / 50;
        for (int i = 0; i < n; i++) {
            float duck = 1f;
            if (voiceEnv != null) duck = 1f - 0.55f * voiceEnv[Math.min(voiceEnv.length - 1, i / win)];
            o[i] = peak > 0 ? (float) (o[i] / peak) * duck : 0;
        }
        return o;
    }

    /** Fits a music track to the video: random start, loops if short, same loudness every time, lowered under the voice. */
    static float[] fromTrack(float[] m, int n, long seed, float[] voiceEnv) {
        float[] o = new float[n];
        if (m == null || m.length == 0) return o;
        int start = m.length > n ? new Random(seed).nextInt(m.length - n + 1) : 0;
        double s = 0;
        for (float v : m) s += v * v;
        double rms = Math.sqrt(s / m.length);
        float g = rms > 0.0005 ? (float) (0.25 / rms) : 1f;
        int win = SR / 50;
        for (int i = 0; i < n; i++) {
            float duck = 1f;
            if (voiceEnv != null) duck = 1f - 0.55f * voiceEnv[Math.min(voiceEnv.length - 1, i / win)];
            float v = m[(start + i) % m.length] * g * duck;
            o[i] = Math.max(-1f, Math.min(1f, v));
        }
        return o;
    }

    /** Original background sound, generated fresh for every video (no copyrighted music, ever). */
    static float[] ambience(String type, int n, long seed) {
        float[] o = new float[n];
        if (type.equals("none")) return o;
        Random r = new Random(seed);
        if (type.equals("wind")) {
            double lp = 0, lp2 = 0;
            double ph1 = r.nextDouble() * 6.28, ph2 = r.nextDouble() * 6.28;
            double f1 = 0.05 + r.nextDouble() * 0.06, f2 = 0.11 + r.nextDouble() * 0.08;
            for (int i = 0; i < n; i++) {
                double t = (double) i / SR;
                double mod = 0.5 + 0.3 * Math.sin(2 * Math.PI * f1 * t + ph1) + 0.2 * Math.sin(2 * Math.PI * f2 * t + ph2);
                double cut = 0.004 + 0.012 * mod;
                lp += cut * ((r.nextDouble() * 2 - 1) - lp);
                lp2 += cut * (lp - lp2);
                o[i] = (float) (lp2 * 1.6 * (0.4 + 0.6 * mod));
            }
        } else {   // warm drone in a random key
            double[] roots = {98.0, 103.83, 110.0, 116.54, 123.47, 130.81, 146.83};
            double root = roots[r.nextInt(roots.length)];
            double[] ratios = {1.0, 1.5, 2.0, r.nextBoolean() ? 1.2 : 1.25, 3.0};
            double[] amps = {0.5, 0.32, 0.22, 0.12, 0.06};
            int k = ratios.length;
            double[] ph = new double[k], lfoF = new double[k], lfoP = new double[k], det = new double[k];
            for (int j = 0; j < k; j++) {
                ph[j] = r.nextDouble() * 6.28;
                lfoF[j] = 0.03 + r.nextDouble() * 0.1;
                lfoP[j] = r.nextDouble() * 6.28;
                det[j] = 1 + (r.nextDouble() - 0.5) * 0.004;
            }
            double lp = 0;
            for (int i = 0; i < n; i++) {
                double t = (double) i / SR;
                double s = 0;
                for (int j = 0; j < k; j++) {
                    double env = 0.55 + 0.45 * Math.sin(2 * Math.PI * lfoF[j] * t + lfoP[j]);
                    s += amps[j] * env * (Math.sin(2 * Math.PI * root * ratios[j] * t + ph[j])
                                        + 0.5 * Math.sin(2 * Math.PI * root * ratios[j] * det[j] * t));
                }
                lp += 0.08 * (s - lp);
                o[i] = (float) (lp * 0.55);
            }
        }
        // normalise ambience to a fixed, quiet level
        float peak = 0;
        for (float v : o) peak = Math.max(peak, Math.abs(v));
        if (peak > 0) for (int i = 0; i < n; i++) o[i] /= peak;
        return o;
    }

    static final class Aac {
        MediaFormat format;
        final ArrayList<byte[]> data = new ArrayList<>();
        final ArrayList<Long> pts = new ArrayList<>();
    }

    static Aac encodeAac(short[] pcm) throws Exception {
        MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SR, 1);
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 160000);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        MediaCodec enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        enc.start();
        Aac out = new Aac();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int pos = 0;
        boolean inDone = false;
        int idle = 0;
        try {
            while (true) {
                if (!inDone) {
                    int ii = enc.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer b = enc.getInputBuffer(ii);
                        b.clear();
                        b.order(ByteOrder.LITTLE_ENDIAN);
                        int n = Math.min(Math.min(b.remaining() / 2, 2048), pcm.length - pos);
                        long t = (long) pos * 1000000L / SR;
                        if (n <= 0) {
                            enc.queueInputBuffer(ii, 0, 0, t, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            b.asShortBuffer().put(pcm, pos, n);
                            enc.queueInputBuffer(ii, 0, n * 2, t, 0);
                            pos += n;
                        }
                    }
                }
                int oi = enc.dequeueOutputBuffer(info, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    out.format = enc.getOutputFormat();
                } else if (oi >= 0) {
                    idle = 0;
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        ByteBuffer ob = enc.getOutputBuffer(oi);
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        byte[] d = new byte[info.size];
                        ob.get(d);
                        out.data.add(d);
                        out.pts.add(info.presentationTimeUs);
                    }
                    enc.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                } else if (inDone && ++idle > 500) {
                    break;
                }
            }
        } finally {
            enc.stop();
            enc.release();
        }
        if (out.format == null) throw new Exception("The audio encoder failed.");
        return out;
    }
}
