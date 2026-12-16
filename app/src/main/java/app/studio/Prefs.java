package app.studio;

import android.content.Context;
import android.content.SharedPreferences;

/** All settings. Every section keeps its own API key, so the sections never share one Google quota. */
public final class Prefs {
    static final String[] SECTIONS = {"quotes", "reel", "kora", "bayt"};

    private Prefs() {}

    public static SharedPreferences p(Context c) { return c.getSharedPreferences("studio", Context.MODE_PRIVATE); }

    public static String s(Context c, String k, String def) {
        String v = p(c).getString(k, null);
        return v == null || v.trim().isEmpty() ? def : v;
    }

    public static void put(Context c, String k, String v) { p(c).edit().putString(k, v == null ? "" : v.trim()).apply(); }

    public static String key(Context c, String section) { return s(c, "key_" + section, ""); }

    public static void setKey(Context c, String section, String v) { put(c, "key_" + section, v); }

    /** When this section last made a video (ms since 1970), 0 = never. */
    public static long last(Context c, String section) { return p(c).getLong("last_" + section, 0); }

    public static void setLast(Context c, String section, long t) { p(c).edit().putLong("last_" + section, t).apply(); }
}
