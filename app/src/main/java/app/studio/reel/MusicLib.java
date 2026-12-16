package app.studio.reel;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.Random;

/** The music tracks the person added from the device (for example from the YouTube Audio Library). */
final class MusicLib {
    private MusicLib() {}

    static JSONArray all(Context c) {
        try { return new JSONArray(Prefs.s(c, Prefs.MUSIC, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static JSONObject find(Context c, String id) {
        JSONArray a = all(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optString("id").equals(id)) return o;
        }
        return null;
    }

    static JSONObject random(Context c) {
        JSONArray a = all(c);
        return a.length() == 0 ? null : a.optJSONObject(new Random().nextInt(a.length()));
    }

    static void add(Context c, String id, String name, String path) {
        try {
            JSONArray a = all(c);
            a.put(new JSONObject().put("id", id).put("name", name).put("path", path).put("credit", ""));
            Prefs.put(c, Prefs.MUSIC, a.toString());
        } catch (Exception ignored) { }
    }

    static void setCredit(Context c, String id, String credit) {
        try {
            JSONArray a = all(c);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && o.optString("id").equals(id)) o.put("credit", credit.trim());
            }
            Prefs.put(c, Prefs.MUSIC, a.toString());
        } catch (Exception ignored) { }
    }

    static void remove(Context c, String id) {
        try {
            JSONArray a = all(c), out = new JSONArray();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                if (o.optString("id").equals(id)) { new File(o.optString("path")).delete(); continue; }
                out.put(o);
            }
            Prefs.put(c, Prefs.MUSIC, out.toString());
        } catch (Exception ignored) { }
    }
}
