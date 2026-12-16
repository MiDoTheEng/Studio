package app.studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PointF;
import android.media.FaceDetector;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Background photos. The person who said the quote always comes first: the main picture of their Wikipedia article,
 * then more portraits / paintings of them from Wikimedia Commons, then a few mood photos. No key, no Gemini.
 */
final class Photos {
    static final class Photo {
        String thumb = "", full = "", credit = "";
        boolean person;     // a picture of the quote's author
        Uri local;          // uploaded from the device
    }

    private Photos() {}

    /** Photos for a quote: author first, then mood. */
    static List<Photo> forQuote(QuoteSource.Quote q) {
        List<Photo> out = new ArrayList<>();
        HashSet<String> used = new HashSet<>();
        String en = q.personEn, name = q.person;
        Photo lead = null;
        if (!en.isEmpty()) lead = wikiLead("en", en);
        if (lead == null && !name.isEmpty()) lead = wikiLead(arabic(name) ? "ar" : "en", name);
        if (lead == null && !en.isEmpty()) lead = wikiLead("ar", name);
        if (lead != null) { lead.person = true; out.add(lead); used.add(lead.full); }
        String who = en.isEmpty() ? name : en;
        if (!who.isEmpty()) {
            for (Photo p : commons(who + " portrait", 6)) {
                if (out.size() >= 5) break;
                if (used.add(p.full) && mentions(p, who)) { p.person = true; out.add(p); }
            }
        }
        String mood = q.theme.isEmpty() ? moodFor(q.cat) : q.theme;
        for (Photo p : commons(mood, 6)) {
            if (out.size() >= 9) break;
            if (used.add(p.full)) out.add(p);
        }
        return out;
    }

    /** Free search from the search box: the Wikipedia picture of whatever was typed first, then Commons results. */
    static List<Photo> search(String query) {
        List<Photo> out = new ArrayList<>();
        HashSet<String> used = new HashSet<>();
        Photo lead = wikiLead(arabic(query) ? "ar" : "en", query);
        if (lead != null) { lead.person = true; out.add(lead); used.add(lead.full); }
        for (Photo p : commons(query, 10)) {
            if (out.size() >= 9) break;
            if (used.add(p.full)) out.add(p);
        }
        return out;
    }

    static String moodFor(String cat) {
        switch (cat) {
            case "love": return "romantic painting couple sunset";
            case "pain": return "rain window melancholy";
            case "solitude": return "lone tree fog";
            case "motivation": return "mountain summit sunrise";
            case "pride": return "lion portrait";
            case "friendship": return "old friends painting";
            case "life": return "road through forest autumn";
            case "philosophy": return "ancient greek statue marble";
            default: return "oil painting landscape";
        }
    }

    private static boolean mentions(Photo p, String who) {
        String c = p.credit.toLowerCase(Locale.ROOT);
        for (String w : who.toLowerCase(Locale.ROOT).split("[^\\p{L}]+"))
            if (w.length() > 3 && c.contains(w)) return true;
        return false;
    }

    static boolean arabic(String s) {
        for (int i = 0; i < s.length(); i++) { char ch = s.charAt(i); if (ch >= 0x0600 && ch <= 0x06FF) return true; }
        return false;
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    /** The main picture of the best-matching Wikipedia article (usually the person's portrait). */
    private static Photo wikiLead(String lang, String q) {
        try {
            String u = "https://" + lang + ".wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=1"
                    + "&prop=pageimages&piprop=thumbnail|name&pithumbsize=1600&gsrsearch=" + enc(q);
            JSONObject pages = new JSONObject(new String(Net.get(u, 2_000_000), StandardCharsets.UTF_8))
                    .optJSONObject("query");
            if (pages == null) return null;
            pages = pages.optJSONObject("pages");
            if (pages == null) return null;
            for (java.util.Iterator<String> it = pages.keys(); it.hasNext(); ) {
                JSONObject pg = pages.getJSONObject(it.next());
                JSONObject th = pg.optJSONObject("thumbnail");
                if (th == null) continue;
                String src = th.optString("source");
                String file = pg.optString("pageimage");
                if (src.isEmpty() || file.toLowerCase(Locale.ROOT).endsWith(".svg")) continue;
                Photo p = new Photo();
                p.full = src;
                p.thumb = thumbOf(src);
                p.credit = pg.optString("title") + " — Wikipedia / Wikimedia Commons";
                return p;
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** Wikimedia Commons file search (photos and paintings only). */
    private static List<Photo> commons(String q, int n) {
        List<Photo> out = new ArrayList<>();
        try {
            String u = "https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search&gsrnamespace=6"
                    + "&gsrlimit=" + n + "&prop=imageinfo&iiprop=url|mime&iiurlwidth=1600&gsrsearch=" + enc(q + " filetype:bitmap");
            JSONObject root = new JSONObject(new String(Net.get(u, 3_000_000), StandardCharsets.UTF_8));
            JSONObject pages = root.optJSONObject("query") == null ? null : root.optJSONObject("query").optJSONObject("pages");
            if (pages == null) return out;
            List<JSONObject> list = new ArrayList<>();
            for (java.util.Iterator<String> it = pages.keys(); it.hasNext(); ) list.add(pages.getJSONObject(it.next()));
            list.sort((a, b) -> a.optInt("index", 99) - b.optInt("index", 99));
            for (JSONObject pg : list) {
                JSONArray ii = pg.optJSONArray("imageinfo");
                if (ii == null || ii.length() == 0) continue;
                JSONObject i = ii.getJSONObject(0);
                String mime = i.optString("mime");
                if (!(mime.equals("image/jpeg") || mime.equals("image/png") || mime.equals("image/webp"))) continue;
                int w = i.optInt("width"), h = i.optInt("height");
                if (w > 0 && h > 0 && Math.max(w, h) < 500) continue;   // too small to fill a phone screen
                Photo p = new Photo();
                p.full = i.optString("thumburl", i.optString("url"));
                p.thumb = thumbOf(p.full);
                p.credit = pg.optString("title").replace("File:", "") + " — Wikimedia Commons";
                if (!p.full.isEmpty()) out.add(p);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Wikimedia thumbnails can be asked for at any width: a small one for the picker. */
    private static String thumbOf(String url) {
        return url.matches(".*/\\d+px-[^/]+$") ? url.replaceAll("/\\d+px-([^/]+)$", "/360px-$1") : url;
    }

    // ------------------------------------------------------------------ loading

    static File cached(Context c, String url) {
        File dir = new File(c.getCacheDir(), "img");
        dir.mkdirs();
        return new File(dir, sha1(url));
    }

    /** Downloads (once) and decodes a picture, at most `maxSide` pixels on its long side. */
    static Bitmap load(Context c, String url, int maxSide) throws Exception {
        File f = cached(c, url);
        if (!f.exists() || f.length() == 0) {
            byte[] d = Net.get(url, 25_000_000);
            File tmp = new File(f.getPath() + ".part");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(d); }
            if (!tmp.renameTo(f)) throw new Exception("cache");
        }
        return decode(f.getPath(), null, c, maxSide);
    }

    static Bitmap loadLocal(Context c, Uri uri, int maxSide) throws Exception {
        return decode(null, uri, c, maxSide);
    }

    private static Bitmap decode(String path, Uri uri, Context c, int maxSide) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        if (path != null) BitmapFactory.decodeFile(path, o);
        else try (InputStream in = c.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
        if (o.outWidth <= 0) throw new Exception("الصورة دي مش بتتفتح.");
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        Bitmap b;
        if (path != null) b = BitmapFactory.decodeFile(path, o);
        else try (InputStream in = c.getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, o); }
        if (b == null) throw new Exception("الصورة دي مش بتتفتح.");
        if (uri != null) b = rotateByExif(c, uri, b);
        return b;
    }

    private static Bitmap rotateByExif(Context c, Uri uri, Bitmap b) {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            android.media.ExifInterface ex = new android.media.ExifInterface(in);
            int o = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            int deg = o == 6 ? 90 : o == 3 ? 180 : o == 8 ? 270 : 0;
            if (deg == 0) return b;
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(deg);
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) b.recycle();
            return r;
        } catch (Exception e) {
            return b;
        }
    }

    /**
     * Where the face is (0..1 of width and height), so the crop keeps it in view; when there's no face, a point a
     * little above the middle, which suits most portraits and paintings.
     */
    static float[] focus(Bitmap b) {
        float[] def = {0.5f, 0.4f};
        try {
            int w = 480;
            if (b.getWidth() < 64) return def;
            int h = Math.round(b.getHeight() * (w / (float) b.getWidth()));
            Bitmap s = Bitmap.createScaledBitmap(b, w, h, true).copy(Bitmap.Config.RGB_565, false);
            FaceDetector.Face[] faces = new FaceDetector.Face[3];
            int n = new FaceDetector(w, h, 3).findFaces(s, faces);
            s.recycle();
            if (n <= 0) return def;
            FaceDetector.Face best = null;
            for (int i = 0; i < n; i++) if (best == null || faces[i].eyesDistance() > best.eyesDistance()) best = faces[i];
            PointF m = new PointF();
            best.getMidPoint(m);
            // eyes are a bit above the middle of the face: aim a little lower so the whole face is centred
            return new float[]{m.x / w, Math.min(0.9f, (m.y + best.eyesDistance() * 0.5f) / h)};
        } catch (Exception e) {
            return def;
        }
    }

    static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            StringBuilder b = new StringBuilder();
            for (byte x : md.digest(s.getBytes(StandardCharsets.UTF_8))) b.append(String.format("%02x", x & 0xff));
            return b.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
