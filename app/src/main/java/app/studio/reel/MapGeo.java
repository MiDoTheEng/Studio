package app.studio.reel;

import android.content.Context;
import android.graphics.Path;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * The countries of the world (Natural Earth, public domain; kept inside the app) and the map's coordinates.
 * World coordinates are Web Mercator, 0..1 from west to east and from north to south.
 */
final class MapGeo {
    static final float UNIT = 4096f;   // paths are stored relative to the country's corner, in 1/4096 of the world

    static final class Country {
        String code, iso2, en, enShort, ar;
        double lx, ly;                  // where its name goes
        double x0, y0, x1, y1;          // everything
        double mx0, my0, mx1, my1;      // the mainland: what the camera frames
        float[][] rings;                // x,y,x,y… relative to x0,y0 in UNITs
        private Path fill, line, fillLo, lineLo;

        String name(boolean arabic) { return arabic && !ar.isEmpty() ? ar : enShort.isEmpty() ? en : enShort; }

        synchronized Path fill(boolean detailed) {
            if (detailed) return fill != null ? fill : (fill = build(0f, false));
            return fillLo != null ? fillLo : (fillLo = build(0.45f, false));
        }

        synchronized Path line(boolean detailed) {
            if (detailed) return line != null ? line : (line = build(0f, true));
            return lineLo != null ? lineLo : (lineLo = build(0.45f, true));
        }

        private Path build(float minStep, boolean stroke) {
            Path p = new Path();
            p.setFillType(Path.FillType.EVEN_ODD);
            float west = (float) ((0 - x0) * UNIT), east = (float) ((1 - x0) * UNIT);
            for (float[] r : rings) {
                boolean pen = false;
                float px = 0, py = 0;
                for (int i = 0; i < r.length; i += 2) {
                    float x = r[i], y = r[i + 1];
                    boolean last = i + 2 >= r.length;
                    if (i > 0 && !last && Math.abs(x - px) + Math.abs(y - py) < minStep) continue;
                    // the 180° line cuts Russia and Fiji in two: fill up to it, but never draw it as a border
                    boolean seam = i > 0 && ((x - west < 0.01f && px - west < 0.01f) || (east - x < 0.01f && east - px < 0.01f));
                    if (!pen || (stroke && seam)) p.moveTo(x, y); else p.lineTo(x, y);
                    pen = true;
                    px = x;
                    py = y;
                }
                if (!stroke) p.close();
            }
            return p;
        }

        /** Is this world point inside the country? */
        boolean contains(double wx, double wy) {
            if (wx < x0 || wx > x1 || wy < y0 || wy > y1) return false;
            float x = (float) ((wx - x0) * UNIT), y = (float) ((wy - y0) * UNIT);
            boolean in = false;
            for (float[] r : rings) {
                int n = r.length / 2;
                for (int i = 0, j = n - 1; i < n; j = i++) {
                    float yi = r[2 * i + 1], yj = r[2 * j + 1];
                    if ((yi > y) != (yj > y) && x < (r[2 * j] - r[2 * i]) * (y - yi) / (yj - yi) + r[2 * i]) in = !in;
                }
            }
            return in;
        }
    }

    private static Map<String, Country> all;

    static double wx(double lon) { return (lon + 180) / 360; }

    static double wy(double lat) {
        double s = Math.sin(Math.toRadians(Math.max(-85.05, Math.min(85.05, lat))));
        return 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI);
    }

    static double lat(double wy) { return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * wy)))); }

    /** Width in world units of so many kilometres at this height on the map. */
    static double km(double km, double wy) { return km / (40075.0 * Math.max(0.09, Math.cos(Math.toRadians(lat(wy))))); }

    static synchronized Map<String, Country> all(Context c) throws IOException {
        if (all != null) return all;
        Map<String, Country> m = new java.util.LinkedHashMap<>();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(c.getAssets().open("map/countries.bin")), 65536))) {
            int n = in.readUnsignedShort();
            for (int i = 0; i < n; i++) {
                Country k = new Country();
                k.code = in.readUTF();
                k.iso2 = in.readUTF();
                k.en = in.readUTF();
                k.enShort = in.readUTF();
                k.ar = in.readUTF();
                k.lx = wx(in.readFloat());
                k.ly = wy(in.readFloat());
                int rn = in.readUnsignedShort();
                double[][] rs = new double[rn][];
                double[][] box = new double[rn][];
                k.x0 = k.y0 = 9;
                k.x1 = k.y1 = -9;
                double biggest = 0;
                for (int r = 0; r < rn; r++) {
                    int cnt = in.readInt();
                    double[] p = new double[cnt * 2];
                    double[] b = {9, 9, -9, -9};
                    int lo = 0, la = 0;
                    for (int q = 0; q < cnt; q++) {
                        lo += varint(in);
                        la += varint(in);
                        double x = wx(lo / 1000.0), y = wy(la / 1000.0);
                        p[2 * q] = x;
                        p[2 * q + 1] = y;
                        b[0] = Math.min(b[0], x); b[1] = Math.min(b[1], y);
                        b[2] = Math.max(b[2], x); b[3] = Math.max(b[3], y);
                    }
                    rs[r] = p;
                    box[r] = b;
                    biggest = Math.max(biggest, (b[2] - b[0]) * (b[3] - b[1]));
                    k.x0 = Math.min(k.x0, b[0]); k.y0 = Math.min(k.y0, b[1]);
                    k.x1 = Math.max(k.x1, b[2]); k.y1 = Math.max(k.y1, b[3]);
                }
                k.mx0 = k.my0 = 9;
                k.mx1 = k.my1 = -9;
                double[] main = null;
                for (double[] b : box) if ((b[2] - b[0]) * (b[3] - b[1]) >= biggest) main = b;
                for (double[] b : box) {
                    if ((b[2] - b[0]) * (b[3] - b[1]) < biggest * 0.04) continue;
                    // a far-away part (French Guiana, Alaska) doesn't pull the camera out
                    double gx = Math.max(0, Math.max(b[0] - main[2], main[0] - b[2])), gy = Math.max(0, Math.max(b[1] - main[3], main[1] - b[3]));
                    if (Math.max(gx, gy) > 0.35 * Math.max(main[2] - main[0], main[3] - main[1])) continue;
                    k.mx0 = Math.min(k.mx0, b[0]); k.my0 = Math.min(k.my0, b[1]);
                    k.mx1 = Math.max(k.mx1, b[2]); k.my1 = Math.max(k.my1, b[3]);
                }
                k.rings = new float[rn][];
                for (int r = 0; r < rn; r++) {
                    float[] f = new float[rs[r].length];
                    for (int q = 0; q < f.length; q += 2) {
                        f[q] = (float) ((rs[r][q] - k.x0) * UNIT);
                        f[q + 1] = (float) ((rs[r][q + 1] - k.y0) * UNIT);
                    }
                    k.rings[r] = f;
                }
                if (rn > 0) m.put(k.code, k);
            }
        }
        all = m;
        return m;
    }

    private static int varint(DataInputStream in) throws IOException {
        long v = 0;
        int sh = 0, b;
        do { b = in.readUnsignedByte(); v |= (long) (b & 127) << sh; sh += 7; } while (b > 127);
        return (int) ((v >>> 1) ^ -(v & 1));
    }

    // ------------------------------------------------------------------ names

    private static String norm(String s) {
        String k = Project.key(s);
        return k.startsWith("ال") && k.length() > 4 ? k.substring(2) : k;
    }

    private static final String[][] ALIASES = {
            {"usa", "USA"}, {"us", "USA"}, {"america", "USA"}, {"unitedstates", "USA"}, {"امريكا", "USA"}, {"الولايات المتحدة", "USA"},
            {"uk", "GBR"}, {"britain", "GBR"}, {"england", "GBR"}, {"بريطانيا", "GBR"}, {"انجلترا", "GBR"}, {"إنجلترا", "GBR"},
            {"uae", "ARE"}, {"emirates", "ARE"}, {"الامارات", "ARE"}, {"ksa", "SAU"}, {"السعودية", "SAU"}, {"turkey", "TUR"}, {"تركيا", "TUR"},
            {"holland", "NLD"}, {"هولندا", "NLD"}, {"russia", "RUS"}, {"روسيا", "RUS"}, {"china", "CHN"}, {"الصين", "CHN"}, {"سوريا", "SYR"},
            {"ايران", "IRN"}, {"كوريا الجنوبية", "KOR"}, {"كوريا الشمالية", "PRK"}, {"southkorea", "KOR"}, {"northkorea", "PRK"},
            {"الكونغو", "COD"}, {"congo", "COD"}, {"ivorycoast", "CIV"}, {"ساحل العاج", "CIV"}, {"czechrepublic", "CZE"}, {"التشيك", "CZE"},
            {"palestine", "PSE"}, {"burma", "MMR"}, {"اليونان", "GRC"}, {"ايرلندا", "IRL"}};

    /** Country code from an Arabic or English name, or "" when it isn't a country. */
    static String find(Context c, String name) {
        String n = name.trim();
        try {
            Map<String, Country> m = all(c);
            if (n.length() == 3 && m.containsKey(n.toUpperCase(Locale.US)) && n.equals(n.toUpperCase(Locale.US)) && n.matches("[A-Z]{3}")) return n;
            String k = norm(n);
            if (k.isEmpty()) return "";
            for (String[] a : ALIASES) if (norm(a[0]).equals(k)) return a[1];
            for (Country x : m.values()) if (norm(x.en).equals(k) || norm(x.enShort).equals(k) || norm(x.ar).equals(k)) return x.code;
        } catch (IOException ignored) { }
        return "";
    }

    // ------------------------------------------------------------------ places

    static double distKm(double la1, double lo1, double la2, double lo2) {
        double a = Math.toRadians(la1), b = Math.toRadians(la2), d = Math.toRadians(lo2 - lo1);
        double s = Math.sin((b - a) / 2), t = Math.sin(d / 2);
        return 12742 * Math.asin(Math.min(1, Math.sqrt(s * s + Math.cos(a) * Math.cos(b) * t * t)));
    }

    /**
     * Checks the script writer's coordinates against Wikipedia (free, no key, one request for all the places).
     * Close: Wikipedia's exact point is used. Far apart: the place is returned so the person can look at it.
     */
    static List<String> verify(List<MapShot.Place> ps) throws Exception {
        List<String> doubt = new ArrayList<>();
        java.util.LinkedHashSet<String> titles = new java.util.LinkedHashSet<>();
        for (MapShot.Place p : ps) if (!p.wiki.isEmpty() && titles.size() < 50) titles.add(p.wiki.replace('_', ' ').replace("|", ""));
        if (titles.isEmpty()) return doubt;
        String url = "https://en.wikipedia.org/w/api.php?action=query&format=json&prop=coordinates&colimit=max&redirects=1&titles="
                + URLEncoder.encode(String.join("|", titles), "UTF-8");
        JSONObject q = new JSONObject(new String(Net.get(url, 2_000_000), StandardCharsets.UTF_8)).optJSONObject("query");
        if (q == null) return doubt;
        Map<String, String> to = new HashMap<>();
        for (String k : new String[]{"normalized", "redirects"}) {
            JSONArray a = q.optJSONArray(k);
            if (a != null) for (int i = 0; i < a.length(); i++) to.put(a.getJSONObject(i).optString("from"), a.getJSONObject(i).optString("to"));
        }
        Map<String, double[]> at = new HashMap<>();
        JSONObject pages = q.optJSONObject("pages");
        if (pages != null) for (java.util.Iterator<String> it = pages.keys(); it.hasNext(); ) {
            JSONObject pg = pages.optJSONObject(it.next());
            double[] ll = coord(pg);
            if (ll != null) at.put(pg.optString("title"), ll);
        }
        for (MapShot.Place p : ps) {
            String t = p.wiki.replace('_', ' ').replace("|", "");
            for (int i = 0; i < 3 && to.containsKey(t); i++) t = to.get(t);
            double[] ll = at.get(t);
            if (ll == null) continue;
            if (distKm(p.lat, p.lon, ll[0], ll[1]) < 300) { p.lat = ll[0]; p.lon = ll[1]; }
            else if (!p.name.isEmpty() && !doubt.contains(p.name)) doubt.add(p.name);
        }
        return doubt;
    }

    private static double[] coord(JSONObject page) {
        JSONArray a = page == null ? null : page.optJSONArray("coordinates");
        JSONObject o = a == null ? null : a.optJSONObject(0);
        if (o == null) return null;
        double la = o.optDouble("lat", Double.NaN), lo = o.optDouble("lon", Double.NaN);
        return Double.isNaN(la) || Double.isNaN(lo) ? null : new double[]{la, lo};
    }

    /** Finds a place the person typed (Arabic or English) on Wikipedia, or null. */
    static MapShot.Place search(String name, boolean arabic) throws Exception {
        String[] langs = arabic ? new String[]{"ar", "en"} : new String[]{"en", "ar"};
        for (String l : langs) {
            String url = "https://" + l + ".wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=6&prop=coordinates&colimit=max&gsrsearch="
                    + URLEncoder.encode(name, "UTF-8");
            JSONObject q = new JSONObject(new String(Net.get(url, 2_000_000), StandardCharsets.UTF_8)).optJSONObject("query");
            JSONObject pages = q == null ? null : q.optJSONObject("pages");
            if (pages == null) continue;
            int best = 999;
            double[] at = null;
            for (java.util.Iterator<String> it = pages.keys(); it.hasNext(); ) {
                JSONObject pg = pages.optJSONObject(it.next());
                double[] ll = coord(pg);
                if (ll != null && pg.optInt("index", 99) < best) { best = pg.optInt("index", 99); at = ll; }
            }
            if (at != null && Math.abs(at[0]) <= 84) return new MapShot.Place(name, at[0], at[1]);
        }
        return null;
    }
}
