package app.studio.reel;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns text into speech (Gemini or Azure). Results are cached, so a new look never pays for the voice twice. */
final class Tts {
    static final class Pcm {
        short[] s;
        int rate;
        Pcm(short[] s, int rate) { this.s = s; this.rate = rate; }
    }

    static volatile String forceEngine;   // set by the generator to read a whole video with one engine
    static volatile boolean fellBack;     // true when a scene had to use the phone voice because Gemini ran out

    static final String LITE_TTS = "gemini-3.8-flash-lite-tts";

    private Tts() {}

    static Pcm speak(Context c, String text, String lang) throws Exception {
        return speak(c, text, lang, forceEngine != null ? forceEngine : Prefs.s(c, Prefs.ENGINE));
    }

    static Pcm speak(Context c, String text, String lang, String engine) throws Exception {
        boolean ar = lang.equals("ar");
        String id = engine + "|" + lang + "|" + (engine.equals("device") ? "phone" + Prefs.s(c, Prefs.DEV_VOICE + lang) : engine.equals("azure")
                ? Prefs.s(c, ar ? Prefs.AZ_VOICE_AR : Prefs.AZ_VOICE_EN)
                : Prefs.s(c, Prefs.GEM_TTS_MODEL) + "|" + Prefs.s(c, ar ? Prefs.GEM_VOICE_AR : Prefs.GEM_VOICE_EN) + "|"
                  + Prefs.s(c, ar ? Prefs.STYLE_AR : Prefs.STYLE_EN))
                + "|" + text;
        File dir = new File(c.getCacheDir(), "tts");
        dir.mkdirs();
        File f = new File(dir, Util.sha1(id) + ".pcm");
        if (f.exists() && f.length() > 8) {
            try { return read(f); } catch (Exception ignored) { }
        }
        Pcm p = null;
        for (int attempt = 0; ; attempt++) {
            try {
                p = engine.equals("device") ? device(c, text, lang) : engine.equals("azure") ? azure(c, text, lang) : gemini(c, text, lang);
                break;
            } catch (Net.HttpError e) {
                if (e.code == 429 && daily(e) && engine.equals("gemini")) {
                    // both Gemini voice models are out for today: the phone's own voice is free and unlimited
                    fellBack = true;
                    p = device(c, text, lang);
                    break;
                }
                // per-minute voice quota: wait for it to refill and try again
                if (e.code != 429 || attempt >= 3 || daily(e)) throw e;
                try { Thread.sleep(20000L * (attempt + 1)); } catch (InterruptedException ie) { throw e; }
            }
        }
        if (p.s.length < p.rate / 5) throw new Exception("The voice service returned almost no audio.");
        write(f, p);
        return p;
    }

    /** The phone's own text-to-speech: free, works offline, no quota. Less natural than Gemini. */
    static Pcm device(Context c, String text, String lang) throws Exception {
        final java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        final int[] st = {-1};
        android.speech.tts.TextToSpeech[] tts = new android.speech.tts.TextToSpeech[1];
        tts[0] = new android.speech.tts.TextToSpeech(c.getApplicationContext(), status -> { st[0] = status; ready.countDown(); });
        try {
            if (!ready.await(10, java.util.concurrent.TimeUnit.SECONDS) || st[0] != android.speech.tts.TextToSpeech.SUCCESS)
                throw new Exception("The phone's voice is not available. Install Google Speech Services or pick another voice in Settings.");
            java.util.Locale loc = lang.equals("ar") ? new java.util.Locale("ar") : java.util.Locale.US;
            int r = tts[0].setLanguage(loc);
            if (r == android.speech.tts.TextToSpeech.LANG_MISSING_DATA || r == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED)
                throw new Exception("The phone has no " + (lang.equals("ar") ? "Arabic" : "English")
                        + " voice installed. Add it in Settings → Language → Text-to-speech, or pick another voice.");
            pickVoice(c, tts[0], lang);
            tts[0].setSpeechRate(lang.equals("ar") ? 0.94f : 0.97f);
            File wav = new File(c.getCacheDir(), "dev_tts.wav");
            if (wav.exists()) wav.delete();
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            final boolean[] ok = {false};
            tts[0].setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { ok[0] = true; done.countDown(); }
                @Override public void onError(String id) { done.countDown(); }
            });
            // long texts are read in pieces (the engine limits the length of one request)
            List<short[]> chunks = new ArrayList<>();
            int rate = 22050;
            String[] parts = text.split("(?<=[.!?؟،,؛;:])\\s+");
            StringBuilder cur = new StringBuilder();
            List<String> pieces = new ArrayList<>();
            for (String s : parts) {
                if (cur.length() + s.length() > 300 && cur.length() > 0) { pieces.add(cur.toString()); cur.setLength(0); }
                cur.append(s).append(' ');
            }
            if (cur.toString().trim().length() > 0) pieces.add(cur.toString().trim());
            int total = 0;
            for (String piece : pieces) {
                if (wav.exists()) wav.delete();
                ok[0] = false;
                final java.util.concurrent.CountDownLatch d2 = new java.util.concurrent.CountDownLatch(1);
                tts[0].setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { ok[0] = true; d2.countDown(); }
                    @Override public void onError(String id) { d2.countDown(); }
                });
                int q = tts[0].synthesizeToFile(piece, new android.os.Bundle(), wav, "p" + total);
                if (q != android.speech.tts.TextToSpeech.SUCCESS) throw new Exception("The phone's voice could not record.");
                if (!d2.await(60, java.util.concurrent.TimeUnit.SECONDS) || !ok[0] || !wav.exists() || wav.length() < 100)
                    throw new Exception("The phone's voice could not record this text.");
                byte[] b = new byte[(int) wav.length()];
                try (DataInputStream in = new DataInputStream(new FileInputStream(wav))) { in.readFully(b); }
                Pcm one = decode(b, 22050);
                rate = one.rate;
                short[] s = one.s;
                int n = s.length;
                chunks.add(s);
                total += n + rate / 6;
            }
            short[] all = new short[total];
            int pos = 0;
            for (short[] s : chunks) { System.arraycopy(s, 0, all, pos, s.length); pos += s.length + rate / 6; }
            return new Pcm(all, rate);
        } finally {
            try { tts[0].shutdown(); } catch (Exception ignored) { }
        }
    }

    private static List<android.speech.tts.Voice> usable(android.speech.tts.TextToSpeech t, String lang) {
        List<android.speech.tts.Voice> out = new ArrayList<>();
        try {
            for (android.speech.tts.Voice v : t.getVoices()) {
                if (v == null || v.getLocale() == null) continue;
                String l = v.getLocale().getLanguage();
                if (!(l.equals(lang) || (lang.equals("ar") && l.equals("ara")) || (lang.equals("en") && l.equals("eng")))) continue;
                if (v.getFeatures() != null && v.getFeatures().contains(android.speech.tts.TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                out.add(v);
            }
        } catch (Exception ignored) { }   // some engines can't list their voices: their default is used
        out.sort((a, b) -> a.getQuality() != b.getQuality() ? b.getQuality() - a.getQuality()
                : a.isNetworkConnectionRequired() != b.isNetworkConnectionRequired() ? (a.isNetworkConnectionRequired() ? 1 : -1)
                : a.getName().compareTo(b.getName()));
        return out;
    }

    /** The voice the person chose; without a choice, the engine's own default. */
    private static void pickVoice(Context c, android.speech.tts.TextToSpeech t, String lang) {
        String want = Prefs.s(c, Prefs.DEV_VOICE + lang);
        if (want.isEmpty()) return;
        for (android.speech.tts.Voice v : usable(t, lang)) if (v.getName().equals(want)) { t.setVoice(v); return; }
    }

    /** The phone's voices for a language, best first: {name, "online" or ""}. */
    static List<String[]> voices(Context c, String lang) throws Exception {
        final java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        final int[] st = {-1};
        android.speech.tts.TextToSpeech t = new android.speech.tts.TextToSpeech(c.getApplicationContext(), s -> { st[0] = s; ready.countDown(); });
        try {
            if (!ready.await(10, java.util.concurrent.TimeUnit.SECONDS) || st[0] != android.speech.tts.TextToSpeech.SUCCESS)
                throw new Exception("The phone's voice is not available. Install “Speech Services by Google” from the Play Store.");
            List<String[]> out = new ArrayList<>();
            for (android.speech.tts.Voice v : usable(t, lang)) out.add(new String[]{v.getName(), v.isNetworkConnectionRequired() ? "online" : ""});
            return out;
        } finally {
            try { t.shutdown(); } catch (Exception ignored) { }
        }
    }

    /** True when Google says the per-DAY allowance is used up (waiting a minute will not help). */
    static boolean daily(Net.HttpError e) {
        String m = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
        return m.contains("per day") || m.contains("perday");
    }

    // ---------------- Gemini ----------------

    private static Pcm gemini(Context c, String text, String lang) throws Exception {
        boolean ar = lang.equals("ar");
        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("Add your Gemini API key in Settings.");
        String style = Prefs.s(c, ar ? Prefs.STYLE_AR : Prefs.STYLE_EN);
        String voice = Prefs.s(c, ar ? Prefs.GEM_VOICE_AR : Prefs.GEM_VOICE_EN);

        JSONObject body = new JSONObject()
            .put("model", Prefs.s(c, Prefs.GEM_TTS_MODEL))
            .put("input", new JSONArray().put(new JSONObject()
                .put("type", "user_input")
                .put("content", new JSONArray().put(new JSONObject()
                    .put("type", "text")
                    .put("text", text)
                    .put("annotations", new JSONArray().put(new JSONObject()
                        .put("type", "speech_metadata")
                        .put("style", style)))))))
            .put("response_format", new JSONObject().put("type", "audio"))
            .put("generation_config", new JSONObject()
                .put("speech_config", new JSONArray().put(new JSONObject()
                    .put("voice", voice))));

        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);
        byte[] resp;
        try {
            resp = Net.post("https://generativelanguage.googleapis.com/v1beta/interactions", h,
                    body.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Net.HttpError e) {
            // main voice model overloaded even after retries: use the lighter model with the same voice
            boolean busy = e.code == 500 || e.code == 502 || e.code == 503 || e.code == 504;
            // the daily allowance of the main voice model is used up: the lite model has its own allowance
            if (!(busy || (e.code == 429 && daily(e))) || body.optString("model").equals(LITE_TTS)) throw e;
            body.put("model", LITE_TTS);
            resp = Net.post("https://generativelanguage.googleapis.com/v1beta/interactions", h,
                    body.toString().getBytes(StandardCharsets.UTF_8));
        }
        JSONObject root = new JSONObject(new String(resp, StandardCharsets.UTF_8));

        List<String[]> found = new ArrayList<>();   // {base64, mime}
        collectAudio(root, found);
        if (found.isEmpty()) throw new Exception("Gemini returned no audio. Check the TTS model name in Settings.");
        String[] last = found.get(found.size() - 1);
        byte[] audio = Base64.decode(last[0], Base64.DEFAULT);
        int rate = 24000;
        Matcher m = Pattern.compile("rate=(\\d+)").matcher(last[1] == null ? "" : last[1]);
        if (m.find()) rate = Integer.parseInt(m.group(1));
        return decode(audio, rate);
    }

    /** Finds base64 audio anywhere in the answer (works for both the Interactions and generateContent shapes). */
    private static void collectAudio(Object o, List<String[]> out) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            String data = j.optString("data", null);
            String type = j.optString("type", "");
            String mime = j.optString("mime_type", j.optString("mimeType", ""));
            if (data != null && data.length() > 200 && (type.equals("audio") || mime.startsWith("audio"))) {
                out.add(new String[]{data, mime});
                return;
            }
            JSONArray names = j.names();
            if (names != null) for (int i = 0; i < names.length(); i++) collectAudio(j.opt(names.optString(i)), out);
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) collectAudio(a.opt(i), out);
        }
    }

    // ---------------- Azure ----------------

    private static Pcm azure(Context c, String text, String lang) throws Exception {
        boolean ar = lang.equals("ar");
        String key = Prefs.s(c, Prefs.AZ_KEY);
        if (key.isEmpty()) throw new Exception("Add your Azure Speech key in Settings.");
        String region = Prefs.s(c, Prefs.AZ_REGION).toLowerCase().replaceAll("\\s+", "");
        String voice = Prefs.s(c, ar ? Prefs.AZ_VOICE_AR : Prefs.AZ_VOICE_EN);
        String xmlLang = voice.length() >= 5 ? voice.substring(0, 5) : (ar ? "ar-SA" : "en-US");
        String rate = ar ? "-4%" : "+0%";
        String ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='" + xmlLang + "'>"
                + "<voice name='" + voice + "'><prosody rate='" + rate + "'>" + esc(text) + "</prosody></voice></speak>";

        Map<String, String> h = new HashMap<>();
        h.put("Ocp-Apim-Subscription-Key", key);
        h.put("Content-Type", "application/ssml+xml");
        h.put("X-Microsoft-OutputFormat", "raw-24khz-16bit-mono-pcm");
        h.put("User-Agent", "Reel");
        byte[] raw = Net.post("https://" + region + ".tts.speech.microsoft.com/cognitiveservices/v1", h,
                ssml.getBytes(StandardCharsets.UTF_8));
        return decode(raw, 24000);
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    // ---------------- audio decoding ----------------

    /** WAV (any chunk layout) or raw 16-bit little-endian mono PCM. */
    static Pcm decode(byte[] d, int defaultRate) throws Exception {
        if (d.length > 44 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F') {
            ByteBuffer bb = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
            int pos = 12, channels = 1, rate = defaultRate, bits = 16;
            while (pos + 8 <= d.length) {
                String id = new String(d, pos, 4, StandardCharsets.US_ASCII);
                int size = bb.getInt(pos + 4);
                int start = pos + 8;
                if (id.equals("fmt ")) {
                    channels = bb.getShort(start + 2);
                    rate = bb.getInt(start + 4);
                    bits = bb.getShort(start + 14);
                } else if (id.equals("data")) {
                    if (size <= 0 || start + size > d.length) size = d.length - start;
                    int chs = Math.max(1, channels), bps = Math.max(1, bits / 8);
                    int frames = size / (bps * chs);
                    short[] out = new short[frames];
                    for (int i = 0; i < frames; i++) {
                        int sum = 0;
                        for (int ch = 0; ch < chs; ch++) {
                            int at = start + (i * chs + ch) * bps;
                            if (bits == 16) sum += bb.getShort(at);
                            else if (bits == 8) sum += ((d[at] & 0xFF) - 128) << 8;
                            else if (bits == 32) sum += (int) Math.max(-32768, Math.min(32767, bb.getFloat(at) * 32767f));
                            else if (bits == 24) sum += (bb.getShort(at + 1));
                            else throw new Exception("Unsupported audio format (" + bits + "-bit).");
                        }
                        out[i] = (short) (sum / chs);
                    }
                    return new Pcm(out, rate);
                }
                pos = start + size + (size & 1);
            }
            throw new Exception("The audio had no data.");
        }
        short[] out = new short[d.length / 2];
        ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out);
        return new Pcm(out, defaultRate);
    }

    private static void write(File f, Pcm p) {
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            o.writeInt(p.rate);
            o.writeInt(p.s.length);
            for (short x : p.s) o.writeShort(x);
        } catch (Exception ignored) { }
    }

    private static Pcm read(File f) throws Exception {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            int rate = in.readInt();
            int n = in.readInt();
            short[] s = new short[n];
            for (int i = 0; i < n; i++) s[i] = in.readShort();
            return new Pcm(s, rate);
        }
    }
}
