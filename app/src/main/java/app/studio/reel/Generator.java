package app.studio.reel;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Script in, finished Short out: voice → timeline → audio mix → frames → MP4 → saved to Movies/Reel. */
final class Generator {
    static final int FPS = 24;               // 24 fps looks cinematic and costs a fifth less battery than 30
    static final double MAX_SECONDS = 175;   // Shorts can be up to 3 minutes; keep a margin

    interface Listener {
        void onStatus(String text, float progress, Bitmap preview);
    }

    static final class Result {
        Uri uri;
        String title, description;
        double seconds;
        String look;
    }

    private final Context c;
    private final Project pr;
    private final Listener l;
    volatile boolean cancelled;

    Generator(Context c, Project pr, Listener l) {
        this.c = c.getApplicationContext();
        this.pr = pr;
        this.l = (t, p, pv) -> { app.studio.Busy.progress(this.c, p); l.onStatus(t, p, pv); };
    }

    Result run() throws Exception {
        app.studio.Busy.begin(c, "Reel", MainActivity.class);
        boolean ok = false;
        try { Result r = run0(); ok = true; return r; }
        finally { app.studio.Busy.end(c, ok); }
    }

    private Result run0() throws Exception {
        int n = pr.scenes.size();

        if (pr.map) { status("Finding the places…", 0.01f); MapShot.resolve(pr); }

        // ---- 0. photos (free-licence ones the person kept in the review)
        String[] photoPaths = new String[n];
        pr.credits = new ArrayList<>();
        if (!pr.map && (Prefs.s(c, Prefs.PHOTOS).equals("1") || pr.type.equals("quote"))) {
            for (int i = 0; i < n; i++) {
                checkCancel();
                Project.Cand cd = pr.scenes.get(i).chosen();
                if (cd == null) continue;
                status("Fetching photos… " + (i + 1) + " of " + n, 0.01f);
                String path = ImageFinder.fetch(c, cd);
                if (path != null) {
                    photoPaths[i] = path;
                    if (!Project.own(cd.credit) && !pr.credits.contains(cd.credit)) pr.credits.add(cd.credit);
                }
            }
        }

        // ---- 0b. book cover (quote videos): the person's own image, or a free-licence one
        pr.coverPath = "";
        if (pr.type.equals("quote")) {
            if (!pr.coverLocal.isEmpty() && new File(pr.coverLocal).exists()) pr.coverPath = pr.coverLocal;
            else if (pr.coverPick >= 0 && pr.coverPick < pr.coverCands.size()) {
                Project.Cand cc = pr.coverCands.get(pr.coverPick);
                String path = ImageFinder.fetch(c, cc);
                if (path != null) {
                    pr.coverPath = path;
                    if (!Project.own(cc.credit) && !pr.credits.contains(cc.credit)) pr.credits.add(cc.credit);
                }
            }
        }

        pr.silent = true;   // Studio: no voice and no music in any video, except the voice of map videos
        boolean voiced = pr.voiced();
        final boolean mine = pr.sound.equals("mine");
        String voiceEngine = "device";   // the phone's voice; if this phone/tablet has none for the language, Gemini's

        // ---- 1. voice (one clip per scene; cached)
        List<float[]> clips = new ArrayList<>();
        Tts.forceEngine = null;
        Tts.fellBack = false;
        for (int pass = 0; pass < 2; pass++) {
        clips.clear();
        for (int i = 0; i < n; i++) {
            checkCancel();
            status("Recording the voice… " + (i + 1) + " of " + n, 0.02f + 0.3f * i / n);
            if (voiced) {
                Project.Scene sc = pr.scenes.get(i);
                if (mine) {
                    if (!VoiceRec.has(c, sc.rec)) throw new Exception("Scene " + (i + 1) + " has no recording yet.");
                    float[] x = AudioTools.toFloat(VoiceRec.load(c, sc.rec));
                    AudioTools.highPass(x, 75);
                    x = AudioTools.trim(x);
                    AudioTools.normalize(x);
                    clips.add(x);
                } else try {
                    clips.add(clip(Tts.speak(c, sc.spoken(), pr.lang, voiceEngine)));
                } catch (Exception e) {
                    if (voiceEngine.equals("device") && !Prefs.s(c, Prefs.GEM_KEY).isEmpty()) {
                        // no usable phone voice here (e.g. a Huawei tablet has no Arabic voice): read the WHOLE video
                        // with Gemini's voice instead, so one voice reads it all
                        voiceEngine = "gemini";
                        status("صوت الجهاز مش متاح — بيسجّل بصوت Gemini…", 0.02f);
                        clips.clear();
                        i = -1;
                        continue;
                    }
                    if (!pr.soundOptional) throw new Exception(phoneVoiceHelp(pr.lang, e));
                    voiced = false;   // auto mode on a phone without this voice
                    clips.clear();
                    i = -1;
                }
            } else if (pr.silent) {
                double secs = pr.map ? 0.1 : readTime(pr, i);   // map videos have their own timing, below
                clips.add(new float[(int) (secs * AudioTools.SR)]);
            } else clips.add(clip(Tts.speak(c, pr.scenes.get(i).spoken(), pr.lang)));
        }
        // the daily Gemini allowance ran out part-way: record the whole video with the phone voice, so one voice reads it all
        if (Tts.fellBack && Tts.forceEngine == null && !pr.silent) { Tts.forceEngine = "device"; continue; }
        break;
        }
        Tts.forceEngine = null;

        // ---- 2. look + timeline
        checkCancel();
        Look look = Look.make(c, n, pr.type, pr.rtl());
        for (int i = 0; i < n; i++) {
            if (photoPaths[i] == null) continue;
            Look.Scene ls = look.scenes.get(i);
            ls.photoPath = photoPaths[i];
            ls.style = Look.PHOTO;
            ls.particles = 0;
            ls.text = 0xFFFFFFFF;
            ls.accent = Bg.blend(ls.accent, 0xFFFFFFFF, 0.5f);
        }
        if (!pr.fontSpec.isEmpty()) { look.font = pr.fontSpec; look.fontScale = Look.scale(pr.fontSpec); }
        Random r = new Random(look.seed);
        Timeline tl = new Timeline();
        boolean quote = pr.type.equals("quote");
        double t = quote ? 0.8 : 0.12;   // speech from the first moment: no intro (quotes get a short beat to read the first words)
        for (int i = 0; i < n; i++) {
            float[] x = clips.get(i);
            Timeline.Seg s = new Timeline.Seg();
            s.index = i;
            s.start = t;
            s.end = t + (double) x.length / AudioTools.SR;
            if (!pr.type.equals("quote")) addPhrases(s, pr.scenes.get(i).text, x);
            tl.segs.add(s);
            t = s.end;
            if (i + 1 < n) t += 0.28 + r.nextDouble() * 0.14;
        }
        if (pr.map) { tl = voiced ? plan(pr, clips) : plan(pr); t = tl.total - 0.9; }
        double total = t + (quote ? 2.4 : 0.9);
        if (quote) total = Math.max(total, 10);
        if (total > MAX_SECONDS)
            throw new Exception("This would be " + (int) total + " seconds — too long for a Short. Remove some scenes.");
        tl.finish(total);

        // ---- 2b. the map: satellite pictures for every stop of the camera
        MapStage stage = null;
        if (pr.map) {
            stage = new MapStage(c, pr, tl, pr.mapFont(), Prefs.s(c, Prefs.HANDLE));
            int missing = stage.prepare((d, all) -> {
                if (!cancelled) status("Getting the satellite map… " + (d + 1) + " of " + all, 0.05f + 0.28f * d / all);
                else Thread.currentThread().interrupt();
            });
            if (missing > 0) status("Some satellite pictures didn't load — using the built-in map there.", 0.33f);
            pr.credits.addAll(stage.credits());
        }

        // ---- 3. audio mix
        checkCancel();
        status("Mixing the sound…", 0.34f);
        int total_n = (int) (total * AudioTools.SR);
        float[] mix = new float[total_n];
        for (int i = 0; i < n; i++) {
            float[] x = clips.get(i);
            int off = (int) (tl.segs.get(i).start * AudioTools.SR);
            if (pr.map && !voiced) continue;
            for (int k = 0; k < x.length && off + k < total_n; k++) mix[off + k] += x[k];
        }
        if (voiced && pr.fx) effects(mix, stage, n, pr.mapSeed);
        String amb = Prefs.s(c, Prefs.AMBIENCE);
        float[] bg = null;
        float level = 0.11f;
        pr.musicCredit = "";
        String mid = pr.musicId == null ? "" : pr.musicId;
        if (false) {
            try {
                org.json.JSONObject tr = mid.equals("rand") ? MusicLib.random(c) : MusicLib.find(c, mid);
                if (tr != null) {
                    float[] raw = AudioDecoder.decode(tr.optString("path"), 240);
                    bg = AudioTools.fromTrack(raw, total_n, look.seed, AudioTools.envelope(mix));
                    level = 0.14f;
                    pr.musicCredit = tr.optString("credit", "");
                }
            } catch (Exception e) { bg = null; }
        }
        bg = new float[total_n];   // Studio: silent   // quote videos are silent: no voice, no music
        if (bg == null) {
            boolean gen = mid.equals("gen") || amb.equals("music") || !mid.isEmpty();
            bg = gen ? AudioTools.music(total_n, look.seed, AudioTools.envelope(mix))
                    : AudioTools.ambience(amb, total_n, look.seed);
            level = gen ? 0.11f : amb.equals("wind") ? 0.05f : 0.04f;
        }
        if (pr.silent) level *= 2.5f;   // no voice to sit under: let the music be heard
        int fadeIn = AudioTools.SR, fadeOut = (int) (AudioTools.SR * 1.1);
        for (int i = 0; i < total_n; i++) {
            float env = Math.min(1f, (float) i / fadeIn) * Math.min(1f, (float) (total_n - i) / fadeOut);
            mix[i] += bg[i] * level * env;
        }
        float peak = 0;
        for (float v : mix) peak = Math.max(peak, Math.abs(v));
        float g = peak > 0.97f ? 0.97f / peak : 1f;
        short[] pcm = new short[total_n];
        for (int i = 0; i < total_n; i++) pcm[i] = (short) Math.max(-32767, Math.min(32767, mix[i] * g * 32767));
        AudioTools.Aac aac = voiced ? AudioTools.encodeAac(pcm) : null;   // other Reel videos have no sound track

        // ---- 4. video
        File out = new File(c.getCacheDir(), "render.mp4");
        if (out.exists()) out.delete();
        Renderer rd = new Renderer(c, look, tl, pr, Prefs.s(c, Prefs.HANDLE));
        rd.map = stage;
        // you place the words and the picture (Studio's place-things screen), then it renders
        status("رتّب أماكن الكلام والصورة…", 0.62f);
        final double tShow = Math.min(4.0, tl.total * 0.3);
        rd.lay = app.studio.LayoutEditor.forVideo(c, pr.map ? "reelmap" : "reel", Renderer.W, Renderer.H, (part, cv) -> {
            rd.lay = null;
            rd.part = part;
            rd.draw(cv, tShow);
            rd.part = 0;
        });
        Bitmap frame = Bitmap.createBitmap(Renderer.W, Renderer.H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(frame);
        int frames = (int) Math.ceil(total * FPS);
        VideoEncoder ve = VideoEncoder.open(out, aac);
        boolean ok = false;
        try {
            for (int f = 0; f < frames; f++) {
                if (cancelled) throw new InterruptedException();
                double ft = (double) f / FPS;
                rd.draw(cv, ft);
                ve.frame(frame, (long) f * 1_000_000_000L / FPS);
                if (f % 12 == 0) {
                    Bitmap pv = Bitmap.createScaledBitmap(frame, 270, 480, true);
                    l.onStatus("Drawing the video… " + (int) (100f * f / frames) + "%", 0.36f + 0.6f * f / frames, pv);
                }
            }
            ve.finish();
            ok = true;
        } finally {
            if (!ok) ve.release();
            frame.recycle();
            if (stage != null) stage.release();
        }

        // ---- 5. save
        status("Saving…", 0.98f);
        String name = "Reel_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        Uri uri = saveToMovies(out, name);
        out.delete();

        Result res = new Result();
        res.uri = uri;
        res.title = pr.title;
        res.description = pr.fullDescription();
        res.seconds = total;
        addHistory(c, pr, res);
        status("Done", 1f);
        return res;
    }

    /** Seconds a silent scene stays on screen: enough time to read it. */
    private static double readTime(Project pr, int i) {
        int words = pr.scenes.get(i).text.trim().split("\\s+").length;
        if (pr.type.equals("quote")) return Math.max(7, Math.min(20, 4.5 + words * 0.4));
        return Math.max(3.2, Math.min(14, 1.4 + words * 0.36));
    }

    /** Soft sounds under the voice: air for the camera's flights, a chime when a number appears. */
    static void effects(float[] mix, MapStage stage, int n, long seed) {
        for (int i = 0; i < n; i++) {
            double[] f = stage.flightSound(i);
            if (f[2] > 0) AudioTools.swoosh(mix, (int) ((f[0] - 0.05) * AudioTools.SR), f[1] + 0.25, seed + i, (float) (0.1 * f[2]));
            double at = stage.numberAt(i);
            if (at >= 0) AudioTools.chime(mix, (int) (at * AudioTools.SR), 0.045f);
        }
    }

    /** Timing of a map video with a voice: every scene lasts as long as it is spoken, and captions follow the pauses. */
    static Timeline plan(Project pr, List<float[]> clips) {
        Timeline tl = new Timeline();
        double t = 0.25;
        for (int i = 0; i < pr.scenes.size(); i++) {
            float[] x = clips.get(i);
            Timeline.Seg s = new Timeline.Seg();
            s.index = i;
            s.start = t;
            s.end = t + (double) x.length / AudioTools.SR;
            addPhrases(s, pr.scenes.get(i).text, x);
            tl.segs.add(s);
            // a very short line still leaves the camera time to arrive and the map time to be seen
            t = Math.max(s.end + 0.38, s.start + 2.6);
        }
        tl.finish(tl.segs.get(tl.segs.size() - 1).end + 1.4);
        return tl;
    }

    /** Timing of a map video (no randomness, so the review screen's previews match the video). */
    static Timeline plan(Project pr) {
        Timeline tl = new Timeline();
        double t = 0.12;
        for (int i = 0; i < pr.scenes.size(); i++) {
            Timeline.Seg s = new Timeline.Seg();
            s.index = i;
            s.start = t;
            s.end = t + readTime(pr, i);
            List<String> ph = Phrases.split(pr.scenes.get(i).text);
            double sum = 0, at = 0;
            for (String x : ph) sum += Math.max(4, x.length());
            for (String x : ph) {
                Timeline.Phrase p = new Timeline.Phrase();
                p.text = x;
                p.start = s.start + (s.end - s.start) * at / sum;
                at += Math.max(4, x.length());
                p.end = s.start + (s.end - s.start) * at / sum;
                s.phrases.add(p);
            }
            tl.segs.add(s);
            t = s.end + (i + 1 < pr.scenes.size() ? 0.34 : 0);
        }
        tl.finish(t + 0.9);
        return tl;
    }

    /** Caption phrases for one scene, each timed to the real voice (snapped to the natural pauses). */
    private static void addPhrases(Timeline.Seg s, String text, float[] x) {
        List<String> ph = Phrases.split(text);
        int k = ph.size();
        double[] w = new double[k];
        double sum = 0;
        for (int i = 0; i < k; i++) { w[i] = Math.max(1, ph.get(i).replaceAll("\\s", "").length()); sum += w[i]; }
        int[] b = new int[k + 1];
        b[0] = 0;
        b[k] = x.length;
        double acc = 0;
        int minGap = AudioTools.SR / 4;
        for (int i = 1; i < k; i++) {
            acc += w[i - 1];
            int cut = AudioTools.snapToPause(x, acc / sum, 0.10);
            int lo = b[i - 1] + minGap, hi = x.length - minGap * (k - i);
            if (cut < lo || cut > hi) cut = (int) (x.length * (acc / sum));
            b[i] = Math.max(b[i - 1] + 1, cut);
        }
        for (int i = 0; i < k; i++) {
            Timeline.Phrase p = new Timeline.Phrase();
            p.text = ph.get(i);
            p.start = s.start + (double) b[i] / AudioTools.SR;
            p.end = s.start + (double) b[i + 1] / AudioTools.SR;
            s.phrases.add(p);
        }
    }

    private float[] clip(Tts.Pcm p) {
        float[] x = AudioTools.trim(AudioTools.toFloat(p));
        AudioTools.normalize(x);
        return x;
    }

    private void status(String s, float p) { l.onStatus(s, p, null); }

    private void checkCancel() throws InterruptedException { if (cancelled) throw new InterruptedException(); }

    private Uri saveToMovies(File src, String name) throws Exception {
        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Reel");
        v.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("Could not save to Movies.");
        try (InputStream in = new FileInputStream(src); OutputStream o = cr.openOutputStream(uri)) {
            if (o == null) throw new Exception("Could not save to Movies.");
            byte[] buf = new byte[65536];
            int k;
            while ((k = in.read(buf)) > 0) o.write(buf, 0, k);
        }
        v.clear();
        v.put(MediaStore.Video.Media.IS_PENDING, 0);
        cr.update(uri, v, null, null);
        return uri;
    }

    // ---------------- history

    static JSONArray history(Context c) {
        try { return new JSONArray(Prefs.s(c, Prefs.HISTORY, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static void addHistory(Context c, Project p, Result r) {
        try {
            JSONArray h = history(c);
            JSONObject e = new JSONObject()
                    .put("t", System.currentTimeMillis())
                    .put("id", p.id())
                    .put("uri", r.uri.toString())
                    .put("title", r.title)
                    .put("desc", r.description)
                    .put("sec", r.seconds)
                    .put("lang", p.lang)
                    .put("topic", p.topic)
                    .put("project", p.toJson());
            h.put(e);
            JSONArray trimmed = new JSONArray();
            for (int i = Math.max(0, h.length() - 500); i < h.length(); i++) trimmed.put(h.get(i));
            Prefs.put(c, Prefs.HISTORY, trimmed.toString());
        } catch (Exception ignored) { }
    }

    static void removeHistory(Context c, long t) {
        JSONArray h = history(c), out = new JSONArray();
        for (int i = 0; i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e != null && e.optLong("t") != t) out.put(e);
        }
        Prefs.put(c, Prefs.HISTORY, out.toString());
    }

    /** Most recent time a video of this topic was made, or 0. */
    static long lastMade(Context c, String id) {
        JSONArray h = history(c);
        long last = 0;
        for (int i = 0; i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e != null && id.equals(e.optString("id"))) last = Math.max(last, e.optLong("t"));
        }
        return last;
    }

    /** Different topics made today. */
    static int madeToday(Context c) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        long start = cal.getTimeInMillis();
        JSONArray h = history(c);
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e != null && e.optLong("t") >= start) ids.add(e.optString("id"));
        }
        return ids.size();
    }

    /** Why the phone voice didn't work, and what to do — in plain words. */
    static String phoneVoiceHelp(String lang, Exception e) {
        boolean ar = lang.equals("ar");
        return "الجهاز ده مفيهوش صوت " + (ar ? "عربي" : "إنجليزي") + " يقرا الفيديو"
                + " (تابلت هواوي مثلاً صوته الداخلي صيني وإنجليزي بس).\n\n"
                + "الحلول: اختار «صوتي أنا» وسجّل بنفسك، أو «من غير صوت»، أو حط مفتاح Gemini لقسم Reel "
                + "(الشاشة الرئيسية ← مفاتيح API) والتطبيق هيقرا بصوت Gemini لوحده لما صوت الجهاز مايبقاش موجود."
                + "\n\n(" + (e.getMessage() == null ? e.toString() : e.getMessage()) + ")";
    }
}
