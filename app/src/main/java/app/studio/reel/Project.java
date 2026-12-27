package app.studio.reel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** One video: the topic, the script (scenes) and everything the script writer adds (captions, safety, sources). */
final class Project {
    static final class Scene {
        String text = "";    // what is shown (captions) and spoken
        String voice = "";   // what is sent to the voice (Arabic: fully vowelled); empty = same as text
        String big = "";     // optional big key word / number shown for this scene
        String imageQuery = "";                 // what to search for as a free-licence photo ("" = none)
        List<Cand> cands = new ArrayList<>();   // photo candidates found for this scene
        int pick = -1;                          // chosen candidate, -1 = no photo (a drawn background is used)
        MapShot map = new MapShot();            // map videos: what the map shows during this scene
        String rec = "";                        // map videos: the person's own recording of this scene
        String recText = "";                    // the words it was recorded with
        Cand chosen() { return pick >= 0 && pick < cands.size() ? cands.get(pick) : null; }
        Scene() {}
        Scene(String t, String v, String b) {
            text = t == null ? "" : t.trim();
            voice = v == null ? "" : v.trim();
            big = b == null ? "" : b.trim();
        }
        String spoken() { return voice.isEmpty() ? text : voice; }
    }

    /** A free-licence photo found for a scene. */
    static final class Cand {
        String url = "", thumb = "", credit = "";
    }

    List<String> credits = new ArrayList<>();   // photo credits of the last render, added to the description

    String topic = "", lang = "ar", type = "auto", length = "normal";
    boolean map;                 // a map video: satellite map, flying camera, countries that light up
    long mapSeed;                // colours and lettering of the map video; "Another look" changes it
    String sound = "phone";      // map videos: "phone" = the phone's voice, "mine" = own recordings, "silent"
    boolean fx = true;           // map videos with a voice: soft camera and number sounds
    boolean soundOptional;       // auto mode: no phone voice installed → make it silent instead of failing
    boolean voiced() { return map && !sound.equals("silent"); }
    private static final String[] MAP_FONTS = {"a:Cairo.ttf:900", "a:Almarai-Bold.ttf", "a:Tajawal-Bold.ttf", "a:Changa.ttf:800"};
    String mapFont() { return fontSpec.isEmpty() ? MAP_FONTS[(int) (Math.abs(mapSeed / 7) % MAP_FONTS.length)] : fontSpec; }
    String label = "", title = "", description = "";
    int layout = 0;              // quote videos: 0 = big centred quote, 1 = smaller quote at the top
    boolean silent = true;      // quote videos: no spoken voice, just text and music
    String bookTitle = "";       // quote videos: English title of the book, to look for a free cover
    List<Cand> coverCands = new ArrayList<>();
    int coverPick = -1;
    int coverSize = 360;         // cover height in video pixels
    int coverX = 50;             // horizontal centre, % of the width
    int coverY = 0;              // vertical centre, % of the height; 0 = right under the quote
    int coverFrame = 0;          // 0 none, 1 white, 2 gold, 3 black, 4 accent colour
    String fontSpec = "";        // "" = chosen automatically, else a Look font spec
    String coverLocal = "";      // a cover image the person added from the device
    String coverPath = "";       // cover file used by the renderer
    String source = "";          // quote videos: the book, speech or year the quote comes from
    String musicId = "";         // "" = default sound from Settings, "gen" = generated music, "rand" = random track, else a library track id
    String musicCredit = "";     // credit line of the library track used in the last render
    List<Scene> scenes = new ArrayList<>();
    List<String> tags = new ArrayList<>();
    List<String> sources = new ArrayList<>();
    boolean adSafe = true;
    String adIssue = "";
    String sensitive = "";      // short note when the topic is a tragedy, war, death, etc.
    boolean verified = true;    // false when the writer could not confirm the facts with search
    String note = "";           // anything the writer wants the person to double-check
    boolean checked = false;

    boolean rtl() { return lang.equals("ar"); }

    String id() { return Util.sha1(lang + "|" + topic.trim().toLowerCase()).substring(0, 16); }

    int words() {
        int n = 0;
        for (Scene s : scenes) n += wordCount(s.text);
        return n;
    }

    static int wordCount(String s) {
        if (s == null || s.trim().isEmpty()) return 0;
        return s.trim().split("\\s+").length;
    }

    String hashtagLine() {
        StringBuilder b = new StringBuilder();
        for (String t : tags) {
            String x = t.trim().replace("#", "").replaceAll("\\s+", "_");
            if (x.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append('#').append(x);
        }
        return b.toString();
    }

    static final String OWN_PHOTO = "Your own photo";

    /** A photo the person uploaded: it is theirs, so it never goes in the description. */
    static boolean own(String credit) { return credit == null || credit.trim().isEmpty() || credit.trim().equals(OWN_PHOTO); }

    String fullDescription() {
        String d = description.trim();
        if (!sources.isEmpty()) {
            StringBuilder sb = new StringBuilder(lang.equals("ar") ? "المصادر: " : "Sources: ");
            for (int i = 0; i < sources.size(); i++) { if (i > 0) sb.append("، "); sb.append(sources.get(i)); }
            if (lang.equals("en")) sb = new StringBuilder(sb.toString().replace("،", ","));
            d = d.isEmpty() ? sb.toString() : d + "\n" + sb;
        }
        List<String> shown = new ArrayList<>();
        for (String c : credits) if (!own(c)) shown.add(c);   // photos you uploaded yourself are never credited
        if (!shown.isEmpty()) {
            StringBuilder sb = new StringBuilder(lang.equals("ar") ? "الصور:" : "Images:");
            for (String c : shown) sb.append("\n- ").append(c);
            d = d.isEmpty() ? sb.toString() : d + "\n" + sb;
        }
        if (!musicCredit.isEmpty()) {
            String m = (lang.equals("ar") ? "الموسيقى: " : "Music: ") + musicCredit;
            d = d.isEmpty() ? m : d + "\n" + m;
        }
        String h = hashtagLine();
        return h.isEmpty() ? d : d + "\n\n" + h;
    }

    /** Letters only: no harakat, unified alef/hamza forms, lower case. Used to prove the vowelled text has the same words. */
    static String key(String s) {
        if (s == null) return "";
        s = s.replaceAll("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]", "");
        s = s.replaceAll("[إأآٱ]", "ا").replace('ى', 'ي').replace('ة', 'ه')
             .replace('ؤ', 'و').replace('ئ', 'ي').replace("ء", "");
        s = s.replaceAll("[^\\p{L}]", "");
        return s.toLowerCase();
    }

    /**
     * True if every word of `text` (words with digits are skipped, they may be spelled out) appears in `voice`
     * in the same order, so the voice says what the captions show.
     */
    static boolean sameWords(String text, String voice) {
        String[] tw = text.trim().split("\\s+");
        String[] vw = voice.trim().split("\\s+");
        int j = 0;
        for (String w : tw) {
            if (w.matches(".*[0-9٠-٩].*")) continue;
            String k = key(w);
            if (k.isEmpty()) continue;
            boolean found = false;
            while (j < vw.length) {
                if (key(vw[j++]).equals(k)) { found = true; break; }
            }
            if (!found) return false;
        }
        return true;
    }

    JSONObject toJson() {
        try {
            JSONObject j = new JSONObject();
            JSONArray sc = new JSONArray();
            for (Scene s : scenes) {
                JSONArray cd = new JSONArray();
                for (Cand c : s.cands) cd.put(new JSONObject().put("u", c.url).put("t", c.thumb).put("c", c.credit));
                sc.put(new JSONObject().put("t", s.text).put("v", s.voice).put("b", s.big)
                        .put("q", s.imageQuery).put("k", s.pick).put("cd", cd)
                        .put("m", map ? s.map.toJson() : null).put("rec", s.rec).put("rt", s.recText));
            }
            j.put("topic", topic).put("lang", lang).put("type", type).put("length", length)
             .put("label", label).put("title", title).put("description", description)
             .put("scenes", sc).put("tags", new JSONArray(tags)).put("sources", new JSONArray(sources))
             .put("adSafe", adSafe).put("adIssue", adIssue).put("sensitive", sensitive)
             .put("verified", verified).put("note", note).put("src", source).put("mu", musicId).put("map", map).put("ms", mapSeed).put("snd", sound).put("fx", fx);
            return j;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    static Project fromJson(JSONObject j) {
        Project p = new Project();
        p.topic = j.optString("topic", "");
        p.lang = j.optString("lang", "ar");
        p.type = j.optString("type", "auto");
        p.length = j.optString("length", "normal");
        p.label = j.optString("label", "");
        p.title = j.optString("title", "");
        p.description = j.optString("description", "");
        JSONArray sc = j.optJSONArray("scenes");
        if (sc != null) for (int i = 0; i < sc.length(); i++) {
            JSONObject s = sc.optJSONObject(i);
            if (s == null) continue;
            Scene sc1 = new Scene(s.optString("t"), s.optString("v"), s.optString("b"));
            sc1.imageQuery = s.optString("q", "");
            sc1.pick = s.optInt("k", -1);
            sc1.map = MapShot.fromJson(s.optJSONObject("m"));
            sc1.rec = s.optString("rec", "");
            sc1.recText = s.optString("rt", "");
            JSONArray cd = s.optJSONArray("cd");
            if (cd != null) for (int k = 0; k < cd.length(); k++) {
                JSONObject o = cd.optJSONObject(k);
                if (o == null) continue;
                Cand c = new Cand();
                c.url = o.optString("u");
                c.thumb = o.optString("t");
                c.credit = o.optString("c");
                sc1.cands.add(c);
            }
            p.scenes.add(sc1);
        }
        JSONArray t = j.optJSONArray("tags");
        if (t != null) for (int i = 0; i < t.length(); i++) p.tags.add(t.optString(i));
        JSONArray so = j.optJSONArray("sources");
        if (so != null) for (int i = 0; i < so.length(); i++) p.sources.add(so.optString(i));
        p.adSafe = j.optBoolean("adSafe", true);
        p.adIssue = j.optString("adIssue", "");
        p.sensitive = j.optString("sensitive", "");
        p.verified = j.optBoolean("verified", true);
        p.note = j.optString("note", "");
        p.source = j.optString("src", "");
        p.musicId = j.optString("mu", "");
        p.map = j.optBoolean("map", false);
        p.sound = j.optString("snd", "silent");   // videos made before there was sound stay silent
        p.fx = j.optBoolean("fx", true);
        p.mapSeed = j.optLong("ms", 0);
        p.checked = true;
        return p;
    }
}
