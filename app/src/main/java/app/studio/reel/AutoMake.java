package app.studio.reel;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/** Studio's auto mode: Reel picks a topic people care about, writes the script and makes the Short, with no screens. */
public final class AutoMake {
    private AutoMake() {}

    /** Returns {video uri, title, description}. */
    public static String[] make(Context c, String lang) throws Exception {
        if (Prefs.s(c, Prefs.GEM_KEY).isEmpty()) throw new Exception("Reel محتاج مفتاح Gemini.");
        List<String> avoid = new ArrayList<>();
        try {
            org.json.JSONArray h = new org.json.JSONArray(Prefs.s(c, Prefs.HISTORY, "[]"));
            for (int i = 0; i < h.length() && i < 40; i++) {
                org.json.JSONObject o = h.optJSONObject(i);
                if (o != null) avoid.add(o.optString("title"));
            }
        } catch (Exception ignored) { }
        List<Ai.Idea> ideas = Ai.ideas(c, lang, "auto", avoid);
        if (ideas == null || ideas.isEmpty()) throw new Exception("مفيش أفكار دلوقتي.");
        Ai.Idea d = ideas.get(0);
        Project p = new Project();
        p.topic = d.topic;
        p.lang = lang;
        p.type = d.type == null || d.type.isEmpty() ? "auto" : d.type;
        p.length = "short";
        p.map = Prefs.s(c, Prefs.STYLE).equals("map");
        p.mapSeed = System.currentTimeMillis();
        p.sound = Prefs.s(c, Prefs.MAP_SOUND).equals("silent") ? "silent" : "phone";   // nobody is there to record
        p.fx = Prefs.s(c, Prefs.MAP_FX).equals("1");
        p.soundOptional = true;
        Ai.write(c, p);
        if (!p.map && Prefs.s(c, Prefs.PHOTOS).equals("1")) ImageFinder.find(c, p);
        Generator.Result r = new Generator(c, p, (t, pg, pv) -> { }).run();
        return new String[]{r.uri.toString(), r.title, r.description};
    }
}
