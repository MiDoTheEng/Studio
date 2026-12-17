package app.studio.desktop;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * All settings, in one small file (%APPDATA%\Studio\settings.json) — the Windows twin of the Android app's Prefs.
 * Every section keeps its own API key, so the sections never share one Google quota.
 */
public final class Store {
    static final String[] SECTIONS = {"quotes", "reel", "kora", "bayt"};

    private static JSONObject data;

    private Store() {}

    /** %APPDATA%\Studio (Windows) or ~/.studio elsewhere. */
    static File home() {
        String app = System.getenv("APPDATA");
        File d = app != null && !app.isEmpty() ? new File(app, "Studio") : new File(System.getProperty("user.home"), ".studio");
        d.mkdirs();
        return d;
    }

    static File dir(String name) {
        File d = new File(home(), name);
        d.mkdirs();
        return d;
    }

    /** Where a section's videos go: Videos\Studio\<section>, like Movies/Studio on the phone. */
    static File videos(String section) {
        File base = new File(System.getProperty("user.home"), "Videos");
        if (!base.isDirectory()) base = new File(System.getProperty("user.home"));
        File d = new File(new File(base, "Studio"), section);
        d.mkdirs();
        return d;
    }

    static File pictures() {
        File base = new File(System.getProperty("user.home"), "Pictures");
        if (!base.isDirectory()) base = new File(System.getProperty("user.home"));
        File d = new File(base, "Studio");
        d.mkdirs();
        return d;
    }

    private static synchronized JSONObject d() {
        if (data != null) return data;
        File f = new File(home(), "settings.json");
        try {
            data = f.exists() ? new JSONObject(Files.readString(f.toPath(), StandardCharsets.UTF_8)) : new JSONObject();
        } catch (Exception e) {
            data = new JSONObject();
        }
        return data;
    }

    private static synchronized void save() {
        try {
            File f = new File(home(), "settings.json"), tmp = new File(home(), "settings.json.part");
            Files.writeString(tmp.toPath(), d().toString(), StandardCharsets.UTF_8);
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception ignored) { }
    }

    static synchronized String s(String k, String def) {
        String v = d().optString(k, null);
        return v == null || v.trim().isEmpty() ? def : v;
    }

    static synchronized void put(String k, String v) { d().put(k, v == null ? "" : v.trim()); save(); }

    static synchronized long l(String k, long def) { return d().optLong(k, def); }

    static synchronized void putLong(String k, long v) { d().put(k, v); save(); }

    static String key(String section) { return s("key_" + section, ""); }

    static void setKey(String section, String v) { put("key_" + section, v); }

    /** When this section last made a video (ms since 1970), 0 = never. */
    static long last(String section) { return l("last_" + section, 0); }

    static void setLast(String section, long t) { putLong("last_" + section, t); }
}
