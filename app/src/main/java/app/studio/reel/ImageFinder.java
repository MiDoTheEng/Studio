package app.studio.reel;

import android.content.Context;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Finds free-licence photos (Openverse, which includes Wikimedia Commons). Only CC0, public-domain and CC BY are used:
 * all allow commercial use and only need a credit, which Reel adds to the video description automatically.
 */
final class ImageFinder {
    private ImageFinder() {}

    /** Searches a photo for every scene that asked for one. Returns how many scenes got at least one candidate. */
    static int find(Context c, Project p) {
        int found = 0;
        HashSet<String> used = new HashSet<>();
        for (Project.Scene s : p.scenes) {
            s.cands = new ArrayList<>();
            s.pick = -1;
            if (s.imageQuery.isEmpty()) continue;
            try {
                List<Project.Cand> r = search(s.imageQuery, used);
                String[] w = s.imageQuery.split("\\s+");
                if (r.isEmpty() && w.length > 2) r = search(w[0] + " " + w[1], used);
                if (!r.isEmpty()) {
                    s.cands = r;
                    s.pick = 0;
                    used.add(r.get(0).url);
                    found++;
                }
            } catch (Net.HttpError e) {
                if (e.code == 429) break;   // rate limit: leave the rest with drawn backgrounds
            } catch (Exception ignored) { }
            try { Thread.sleep(250); } catch (InterruptedException ie) { break; }
        }
        return found;
    }

    /** Quote videos: portraits first (only given for people who died long ago), then photos that match the quote's mood. */
    static void findQuote(Project p, String portraitQ, String eraQ, String themeQ) {
        Project.Scene s = p.scenes.get(0);
        s.cands = new ArrayList<>();
        s.pick = -1;
        s.imageQuery = themeQ;
        HashSet<String> used = new HashSet<>();
        String who = p.label == null ? "" : p.label.toLowerCase(Locale.US);
        if (who.contains("machiavelli") || who.contains("\u0645\u0643\u064A\u0627\u0641\u064A\u0644\u064A") || who.contains("\u0645\u064A\u0643\u064A\u0627\u0641\u064A\u0644\u064A") || who.contains("\u0645\u0643\u064A\u0627\u0641\u064A\u0644\u0649")) {
            // the well-known portrait by Santi di Tito (public domain), used as is, with the full-screen card layout
            p.layout = 3;
            try {
                for (Project.Cand cd : commons("Santi di Tito Niccolo Machiavelli portrait", used)) {
                    if (cd.credit.toLowerCase(Locale.US).contains("machiavelli")) { s.cands.add(cd); used.add(cd.url); break; }
                }
            } catch (Exception ignored) { }
            if (s.cands.isEmpty()) {
                Project.Cand cd = new Project.Cand();
                cd.url = "https://commons.wikimedia.org/wiki/Special:FilePath/Santi_di_Tito_-_Niccolo_Machiavelli%27s_portrait_headcrop.jpg?width=1280";
                cd.thumb = cd.url;
                cd.credit = "Santi di Tito, portrait of Niccol\u00F2 Machiavelli \u2014 public domain \u2014 Wikimedia Commons";
                s.cands.add(cd);
                used.add(cd.url);
            }
        }
        String[] qs = {portraitQ, eraQ, themeQ};
        int[] limit = {2, 4, 3};
        for (int k = 0; k < 3; k++) {
            if (qs[k] == null || qs[k].isEmpty()) continue;
            try {
                int added = 0;
                for (Project.Cand cd : search(qs[k], used)) {
                    if (added >= limit[k]) break;
                    s.cands.add(cd);
                    used.add(cd.url);
                    added++;
                }
            } catch (Exception ignored) { }
            try { Thread.sleep(250); } catch (InterruptedException ie) { break; }
        }
        if (!s.cands.isEmpty()) s.pick = 0;
    }

    /** Free-licence cover images of the book (old public-domain editions). Only results whose title matches the book are kept. */
    static void findCover(Project p, String book) {
        p.coverCands = new ArrayList<>();
        p.coverPick = -1;
        if (book == null || book.trim().isEmpty()) return;
        try {
            List<String> words = new ArrayList<>();
            for (String w : book.toLowerCase(Locale.US).split("[^a-z0-9]+")) if (w.length() > 3) words.add(w);
            for (Project.Cand cd : search(book + " book cover", new HashSet<>())) {
                String cr = cd.credit.toLowerCase(Locale.US);
                boolean ok = words.isEmpty();
                for (String w : words) if (cr.contains(w)) { ok = true; break; }
                if (ok && p.coverCands.size() < 3) p.coverCands.add(cd);
            }
        } catch (Exception ignored) { }
        if (!p.coverCands.isEmpty()) p.coverPick = 0;
    }

    static volatile String lastError = "";

    /** Openverse first; if it fails (rate limit, no network access to it) or finds nothing, Wikimedia Commons directly. */
    private static List<Project.Cand> search(String q, HashSet<String> used) throws Exception {
        lastError = "";
        List<Project.Cand> r = new ArrayList<>();
        try { r = openverse(q, used); }
        catch (Exception e) { lastError = "Openverse: " + e.getMessage(); }
        if (!r.isEmpty()) return r;
        try { r = commons(q, used); if (!r.isEmpty()) lastError = ""; }
        catch (Exception e) { lastError += " Commons: " + e.getMessage(); }
        return r;
    }

    /** Photos for one scene from the person's own search words. */
    static void findWith(Project.Scene s, String query) {
        s.cands = new ArrayList<>();
        s.pick = -1;
        s.imageQuery = query;
        try { s.cands = search(query, new HashSet<>()); } catch (Exception e) { lastError = String.valueOf(e.getMessage()); }
        if (!s.cands.isEmpty()) s.pick = 0;
    }

    private static List<Project.Cand> commons(String q, HashSet<String> used) throws Exception {
        String url = "https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search&gsrnamespace=6&gsrlimit=25"
                + "&gsrsearch=" + URLEncoder.encode(q + " filetype:bitmap", "UTF-8")
                + "&prop=imageinfo&iiprop=url%7Csize%7Cextmetadata&iiurlwidth=1280";
        JSONObject j = new JSONObject(new String(Net.get(url, 3_000_000), StandardCharsets.UTF_8));
        JSONObject pages = j.optJSONObject("query") == null ? null : j.getJSONObject("query").optJSONObject("pages");
        List<Project.Cand> out = new ArrayList<>();
        if (pages == null) return out;
        java.util.Iterator<String> it = pages.keys();
        while (it.hasNext() && out.size() < 6) {
            JSONObject pg = pages.optJSONObject(it.next());
            JSONArray ii = pg == null ? null : pg.optJSONArray("imageinfo");
            if (ii == null || ii.length() == 0) continue;
            JSONObject info = ii.optJSONObject(0);
            if (info == null) continue;
            int w = info.optInt("width", 0), h = info.optInt("height", 0);
            if (w < 900 || h < 600) continue;
            JSONObject meta = info.optJSONObject("extmetadata");
            String lic = meta == null || meta.optJSONObject("LicenseShortName") == null ? "" : meta.getJSONObject("LicenseShortName").optString("value", "");
            String low = lic.toLowerCase(Locale.US);
            boolean ok = low.equals("cc0") || low.startsWith("cc0") || low.contains("public domain") || low.equals("pd")
                    || (low.startsWith("cc by") && !low.contains("sa") && !low.contains("nc") && !low.contains("nd"));
            if (!ok) continue;
            String u = info.optString("thumburl", info.optString("url", ""));
            if (u.isEmpty() || used.contains(u)) continue;
            String artist = meta.optJSONObject("Artist") == null ? "" : meta.getJSONObject("Artist").optString("value", "").replaceAll("<[^>]*>", "").trim();
            if (artist.length() > 60) artist = artist.substring(0, 60);
            String title = pg.optString("title", "").replaceFirst("^File:", "").replaceAll("\\.[A-Za-z]{3,4}$", "");
            if (title.length() > 80) title = title.substring(0, 80);
            Project.Cand cd = new Project.Cand();
            cd.url = u;
            cd.thumb = u;
            cd.credit = "“" + title + "”" + (artist.isEmpty() ? "" : " by " + artist) + " — " + lic + " — " + info.optString("descriptionurl", "");
            out.add(cd);
        }
        return out;
    }

    private static List<Project.Cand> openverse(String q, HashSet<String> used) throws Exception {
        String url = "https://api.openverse.org/v1/images/?q=" + URLEncoder.encode(q, "UTF-8")
                + "&license=cc0,pdm,by&mature=false&page_size=20";
        JSONObject j = new JSONObject(new String(Net.get(url, 3_000_000), StandardCharsets.UTF_8));
        JSONArray rs = j.optJSONArray("results");
        List<Project.Cand> out = new ArrayList<>();
        if (rs == null) return out;
        for (int i = 0; i < rs.length() && out.size() < 6; i++) {
            JSONObject o = rs.optJSONObject(i);
            if (o == null) continue;
            String u = o.optString("url", "");
            if (u.isEmpty() || used.contains(u)) continue;
            int w = o.optInt("width", 0), h = o.optInt("height", 0);
            if (w > 0 && (w < 900 || h < 600)) continue;
            Project.Cand cd = new Project.Cand();
            cd.url = u;
            cd.thumb = o.optString("thumbnail", "");
            cd.credit = credit(o);
            out.add(cd);
        }
        return out;
    }

    private static String credit(JSONObject o) {
        String title = o.optString("title", "").trim();
        if (title.length() > 80) title = title.substring(0, 80);
        String by = o.optString("creator", "").trim();
        String lic = o.optString("license", "").toLowerCase(Locale.US);
        String ver = o.optString("license_version", "").trim();
        String name;
        if (lic.equals("cc0")) name = "CC0";
        else if (lic.equals("pdm")) name = "Public Domain";
        else name = "CC " + lic.toUpperCase(Locale.US) + (ver.isEmpty() ? "" : " " + ver);
        String page = o.optString("foreign_landing_url", "");
        StringBuilder b = new StringBuilder(title.isEmpty() ? "Photo" : "“" + title + "”");
        if (!by.isEmpty()) b.append(" by ").append(by);
        b.append(" — ").append(name);
        if (!page.isEmpty()) b.append(" — ").append(page);
        return b.toString();
    }

    /** Downloads the photo (or its smaller preview if the original fails) into the cache. Returns the file path or null. */
    static String fetch(Context c, Project.Cand cd) {
        if (cd.url.startsWith("/")) { File own = new File(cd.url); return own.exists() && decodable(own) ? own.getAbsolutePath() : null; }   // the person's own photo
        File dir = new File(c.getCacheDir(), "img");
        dir.mkdirs();
        File f = new File(dir, Util.sha1(cd.url) + ".img");
        if (f.exists() && f.length() > 1000 && decodable(f)) return f.getAbsolutePath();
        String[] urls = {cd.url, cd.thumb};
        for (String u : urls) {
            if (u == null || u.isEmpty()) continue;
            try {
                byte[] b = Net.get(u, 16_000_000);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(b, 0, b.length, o);
                if (o.outWidth <= 0) continue;
                try (FileOutputStream out = new FileOutputStream(f)) { out.write(b); }
                return f.getAbsolutePath();
            } catch (Exception ignored) { }
        }
        return null;
    }

    private static boolean decodable(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        return o.outWidth > 0;
    }
}
