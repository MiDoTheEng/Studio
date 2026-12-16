package app.studio;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Real filmed backgrounds from Pexels (free stock video; free to use in your videos, no attribution required — we
 * still credit the filmmaker in the description). Needs a free Pexels key. Three results per search; a clip you used
 * is kept on the phone, so it's instant next time.
 */
final class StockVideo {
    static final class Clip {
        String id = "", thumb = "", url = "", user = "", page = "";
        int w, h;
    }

    /** What to look for for each scene (English works best on Pexels). */
    static final String[] SCENE_QUERY = {"snowfall forest fog", "candle flame dark", "rain drops window night",
            "ink in water", "starry night sky", "ocean sunset waves", "desert sand dunes wind", "sunlight rays dust",
            "autumn leaves falling", "incense smoke"};

    private StockVideo() {}

    static String key(Context c) { return Prefs.s(c, "pexels", ""); }

    static List<Clip> search(Context c, String query, int page) throws Exception {
        String key = key(c);
        if (key.isEmpty()) throw new Exception("حط مفتاح Pexels المجاني الأول (إعدادات الاقتباسات).");
        String u = "https://api.pexels.com/videos/search?orientation=portrait&size=medium&per_page=3&page=" + page
                + "&query=" + URLEncoder.encode(query, "UTF-8");
        Map<String, String> h = new HashMap<>();
        h.put("Authorization", key);
        JSONObject r = new JSONObject(new String(Net.get(u, h, 2_000_000), StandardCharsets.UTF_8));
        List<Clip> out = new ArrayList<>();
        JSONArray vids = r.optJSONArray("videos");
        if (vids == null) return out;
        for (int i = 0; i < vids.length(); i++) {
            JSONObject v = vids.getJSONObject(i);
            Clip cl = new Clip();
            cl.id = String.valueOf(v.optLong("id"));
            cl.thumb = v.optString("image");
            cl.page = v.optString("url");
            JSONObject user = v.optJSONObject("user");
            cl.user = user == null ? "" : user.optString("name");
            // the best file that is still light: portrait, about 1080 x 1920, mp4
            JSONArray files = v.optJSONArray("video_files");
            int best = -1, bestScore = Integer.MAX_VALUE;
            if (files != null) for (int k = 0; k < files.length(); k++) {
                JSONObject f = files.getJSONObject(k);
                if (!"video/mp4".equals(f.optString("file_type"))) continue;
                int w = f.optInt("width"), hh = f.optInt("height");
                if (w <= 0 || hh <= 0) continue;
                int score = Math.abs(Math.max(w, hh) - 1920) + (hh < w ? 500 : 0) + (Math.max(w, hh) > 2200 ? 3000 : 0);
                if (score < bestScore) { bestScore = score; best = k; }
            }
            if (best < 0) continue;
            JSONObject f = files.getJSONObject(best);
            cl.url = f.optString("link");
            cl.w = f.optInt("width");
            cl.h = f.optInt("height");
            if (!cl.url.isEmpty()) out.add(cl);
        }
        return out;
    }

    static File file(Context c, Clip cl) {
        File d = new File(c.getFilesDir(), "clips");
        d.mkdirs();
        return new File(d, "pexels_" + cl.id + ".mp4");
    }

    interface Progress { void at(float f); }

    /** Downloads the clip once (kept: the 12 most recent). */
    static File download(Context c, Clip cl, Progress pr) throws Exception {
        File out = file(c, cl);
        if (out.exists() && out.length() > 0) { out.setLastModified(System.currentTimeMillis()); return out; }
        File tmp = new File(out.getPath() + ".part");
        HttpURLConnection con = (HttpURLConnection) new URL(cl.url).openConnection();
        con.setConnectTimeout(20000);
        con.setReadTimeout(30000);
        con.setInstanceFollowRedirects(true);
        con.setRequestProperty("User-Agent", "Studio/1.0 (Android)");
        long total = con.getContentLengthLong(), got = 0;
        try (InputStream in = con.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            int k;
            while ((k = in.read(buf)) > 0) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                o.write(buf, 0, k);
                got += k;
                if (pr != null && total > 0) pr.at(got / (float) total);
            }
        } finally {
            con.disconnect();
        }
        if (!tmp.renameTo(out)) throw new Exception("مقدرتش أحفظ الفيديو.");
        File[] all = out.getParentFile().listFiles((x, n) -> n.endsWith(".mp4"));
        if (all != null && all.length > 12) {
            Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (int i = 12; i < all.length; i++) all[i].delete();
        }
        return out;
    }
}
