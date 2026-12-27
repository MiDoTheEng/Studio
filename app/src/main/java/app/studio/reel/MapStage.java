package app.studio.reel;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableString;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Map videos: one satellite map for the whole Short. The camera flies from scene to scene, countries light up, a line
 * travels along the route, and the words sit on top. The picture always fills the frame.
 */
final class MapStage {
    private static final int W = Renderer.W, H = Renderer.H;
    private static final double RATIO = (double) H / W;
    private static final double MAX_W = 0.44;           // wider than this and the frame would run past the poles
    private static final float EYE = 0.42f;             // the subject sits a little above the middle, clear of the captions
    private static final float LABEL_TOP = 400, LABEL_BOTTOM = 1190, LABEL_LEFT = 60, LABEL_RIGHT = 960;
    private static final int[] COLORS = {0xFFF0413E, 0xFF2F8BFF, 0xFF30C463, 0xFFFF9420, 0xFFA45CF0, 0xFF10BFD4};
    private static final int YELLOW = 0xFFFFD83D;

    interface Status { void on(int done, int all); }

    private static final class Cam {
        double x, y, w;
        Cam(double x, double y, double w) { this.x = x; this.y = y; this.w = w; }
    }

    /** One satellite picture, placed on the map. */
    private static final class Pic {
        double x0, y0, x1, y1, w;
        final List<Object[]> parts = new ArrayList<>();   // {File, x0, x1, Sentinel?}
        Bitmap bmp;
        boolean failed;
    }

    private static final class Name {
        String text;
        double wx, wy;
        float size, dx, dy;     // text centre, in pixels from the projected point
    }

    private static final class Plan {
        MapShot shot;
        Cam cam;
        final List<Pic> pics = new ArrayList<>();     // widest first
        List<Name> names;                             // countries
        List<Name> dots;                              // places
        double[] line;                                // smoothed route, x,y…
        double[] len;                                 // running length along it
    }

    private final Context c;
    private final Project pr;
    private final Timeline tl;
    private final Map<String, MapGeo.Country> geo;
    private final List<Plan> plans = new ArrayList<>();
    private final HashMap<String, Integer> colour = new HashMap<>();
    private final HashMap<String, Pic> picCache = new HashMap<>();
    private final Typeface tf;
    private final String handle;
    private boolean usedS2, usedNasa;
    private Bitmap base;

    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF rect = new RectF();

    MapStage(Context c, Project pr, Timeline tl, String font, String handle) throws Exception {
        this.c = c;
        this.pr = pr;
        this.tl = tl;
        this.handle = handle == null ? "" : handle.trim();
        this.geo = MapGeo.all(c);
        Typeface t = Renderer.loadFont(c, font);
        this.tf = t == null ? Typeface.DEFAULT_BOLD : t;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        text.setTypeface(tf);
        text.setTextAlign(Paint.Align.CENTER);

        int first = (int) (Math.abs(pr.mapSeed) % COLORS.length);
        for (Project.Scene s : pr.scenes)
            for (String k : s.map.countries)
                if (geo.containsKey(k) && !colour.containsKey(k)) colour.put(k, COLORS[(first + colour.size()) % COLORS.length]);

        Cam prev = null;
        for (int i = 0; i < pr.scenes.size(); i++) {
            Plan p = new Plan();
            p.shot = pr.scenes.get(i).map;
            p.cam = frame(p.shot, prev);
            if (prev != null) p.cam.x += Math.rint(prev.x - p.cam.x);   // fly the short way round the globe
            prev = p.cam;
            route(p);
            pictures(p);
            plans.add(p);
        }
    }

    // ================================================================== where the camera goes

    private Cam frame(MapShot s, Cam prev) {
        boolean near = s.zoom.equals("region") || s.zoom.equals("city") || s.zoom.equals("close");
        double[] b = null;
        if (!near || (s.places.isEmpty() && s.route.isEmpty())) {
            for (String k : s.countries) {
                MapGeo.Country g = geo.get(k);
                if (g != null) b = grow(b, g.mx0, g.my0, g.mx1, g.my1);
            }
        }
        for (MapShot.Place p : s.places) { double x = MapGeo.wx(p.lon), y = MapGeo.wy(p.lat); b = grow(b, x, y, x, y); }
        if (!near || s.places.isEmpty())
            for (MapShot.Place p : s.route) { double x = MapGeo.wx(p.lon), y = MapGeo.wy(p.lat); b = grow(b, x, y, x, y); }
        for (MapShot.Army a : s.armies) {   // every force and where it's going stays in the picture
            b = grow(b, MapGeo.wx(a.lon), MapGeo.wy(a.lat), MapGeo.wx(a.lon), MapGeo.wy(a.lat));
            b = grow(b, MapGeo.wx(a.toLon), MapGeo.wy(a.toLat), MapGeo.wx(a.toLon), MapGeo.wy(a.toLat));
        }
        if (b == null) {   // nothing to show in this scene: stay where we are, a little wider
            if (prev != null) return clamp(new Cam(prev.x, prev.y, prev.w * 1.15));
            return clamp(new Cam(MapGeo.wx(25), MapGeo.wy(18), MAX_W));
        }
        double cx = (b[0] + b[2]) / 2, cy = (b[1] + b[3]) / 2;
        double fit = Math.max((b[2] - b[0]) / 0.80, (b[3] - b[1]) / (0.44 * RATIO));
        double min;
        switch (s.zoom) {
            case "world": min = MAX_W; break;
            case "continent": min = MapGeo.km(5200, cy); break;
            case "region": min = MapGeo.km(420, cy); break;
            case "city": min = MapGeo.km(55, cy); break;
            case "close": min = MapGeo.km(11, cy); break;
            default: min = MapGeo.km(s.countries.isEmpty() ? 1100 : 380, cy); fit *= 1.12;
        }
        if (near && s.places.isEmpty() && s.route.isEmpty() && s.armies.isEmpty()) {   // "closer" on a country with no place in it: its middle
            fit = 0;
            MapGeo.Country g = s.countries.isEmpty() ? null : geo.get(s.countries.get(0));
            if (g != null) { cx = g.lx; cy = g.ly; }
        }
        double w = Math.min(MAX_W, Math.max(fit, min));
        return clamp(new Cam(cx, cy + (0.5 - EYE) * w * RATIO, w));
    }

    /** Grows a box, taking the copy of the world that is closest to what's already in it. */
    private static double[] grow(double[] b, double x0, double y0, double x1, double y1) {
        if (b == null) return new double[]{x0, y0, x1, y1};
        double k = Math.rint((b[0] + b[2]) / 2 - (x0 + x1) / 2);
        return new double[]{Math.min(b[0], x0 + k), Math.min(b[1], y0), Math.max(b[2], x1 + k), Math.max(b[3], y1)};
    }

    private static Cam clamp(Cam c) {
        c.w = Math.min(MAX_W, c.w);
        double h = c.w * RATIO / 2;
        c.y = Math.max(0.03 + h, Math.min(0.83 - h, c.y));   // no long stretch of polar ice
        return c;
    }

    private double flight(int i) {
        Timeline.Seg s = tl.segs.get(i);
        return Math.min(1.5, 0.45 * (s.sceneEnd - s.sceneStart));
    }

    /** The slow push-in while a scene is held. */
    private Cam hold(int i, double t) {
        Timeline.Seg s = tl.segs.get(i);
        double p = (t - s.sceneStart) / Math.max(0.5, s.sceneEnd - s.sceneStart);
        Cam k = plans.get(i).cam;
        double w = k.w * (1.04 - 0.07 * Math.max(0, Math.min(1.3, p)));
        return clamp(new Cam(k.x, k.y + (k.w - w) * (EYE - 0.5) * RATIO, w));
    }

    /** When the big number of a scene appears, or -1 when it has none. */
    double numberAt(int i) { return pr.scenes.get(i).big.isEmpty() ? -1 : tl.segs.get(i).sceneStart + flight(i) * 0.6; }

    /** {start, length, strength 0..1} of the camera's flight into a scene. */
    double[] flightSound(int i) {
        double s = tl.segs.get(i).sceneStart, d = flight(i);
        if (i == 0) return new double[]{s, d, 0.6};
        Cam a = plans.get(i - 1).cam, b = plans.get(i).cam;
        double way = Math.hypot(a.x - b.x, a.y - b.y) / Math.max(a.w, b.w) + 0.45 * Math.abs(Math.log(a.w / b.w));
        return new double[]{s, d, way < 0.12 ? 0 : Math.min(1, 0.35 + 0.5 * way)};
    }

    private Cam camera(double t) {
        int i = tl.sceneAt(t);
        double u = (t - tl.segs.get(i).sceneStart) / flight(i);
        Cam to = hold(i, t);
        if (u >= 1) return to;
        Cam from = i > 0 ? hold(i - 1, t) : clamp(new Cam(to.x, to.y, Math.min(MAX_W, Math.max(to.w * 2.4, 0.02))));
        return fly(from, to, Util.ease(u));
    }

    /** Smooth zoom-and-pan (van Wijk & Nuij): pulls out for far jumps, glides for short ones. */
    private static Cam fly(Cam a, Cam b, double u) {
        final double rho = 1.25, r2 = rho * rho;
        double dx = b.x - a.x, dy = b.y - a.y, d = Math.hypot(dx, dy);
        double w, f;
        if (d < 1e-7 || d < 0.002 * Math.min(a.w, b.w)) {
            w = a.w * Math.pow(b.w / a.w, u);
            f = u;
        } else {
            double b0 = (b.w * b.w - a.w * a.w + r2 * r2 * d * d) / (2 * a.w * r2 * d);
            double b1 = (b.w * b.w - a.w * a.w - r2 * r2 * d * d) / (2 * b.w * r2 * d);
            double r0 = asinhNeg(b0), r1 = asinhNeg(b1);
            double s = u * (r1 - r0) / rho;
            w = a.w * Math.cosh(r0) / Math.cosh(rho * s + r0);
            f = a.w / r2 * (Math.cosh(r0) * Math.tanh(rho * s + r0) - Math.sinh(r0)) / d;
            if (u >= 1) f = 1;
        }
        return clamp(new Cam(a.x + dx * f, a.y + dy * f, w));
    }

    /** ln(sqrt(b²+1) - b), without losing precision for big b. */
    private static double asinhNeg(double b) {
        double m = Math.log(Math.sqrt(b * b + 1) + Math.abs(b));
        return b > 0 ? -m : m;
    }

    // ================================================================== satellite pictures

    private void pictures(Plan p) {
        List<Double> widths = new ArrayList<>();
        for (double w = p.cam.w; w < 0.16 || widths.isEmpty(); w *= 5) widths.add(0, w);
        for (double w : widths) {
            Pic k = new Pic();
            k.w = w;
            double hw = w * 0.69, hh = w * RATIO * 0.66;
            k.x0 = p.cam.x - hw;
            k.x1 = p.cam.x + hw;
            k.y0 = Math.max(0, p.cam.y - hh);
            k.y1 = Math.min(1, p.cam.y + hh);
            String key = String.format(Locale.US, "%.7f|%.7f|%.7f", k.x0 - Math.floor(k.x0), k.y0, w) + "|" + Math.floor(k.x0);
            Pic have = picCache.get(key);
            if (have == null) picCache.put(key, have = k);
            p.pics.add(have);
        }
    }

    /** Downloads the pictures the video needs (once; they stay in the cache). Never fails: offline, the built-in map is used. */
    int prepare(Status st) throws InterruptedException {
        List<Pic> all = new ArrayList<>(picCache.values());
        int missing = 0, done = 0;
        for (Pic p : all) {
            if (st != null) st.on(done, all.size());
            if (Thread.interrupted()) throw new InterruptedException();
            if (!fetch(p)) missing++;
            done++;
        }
        MapImagery.trim(c);
        return missing;
    }

    private boolean fetch(Pic p) {
        if (!p.parts.isEmpty()) return true;
        if (p.failed) return false;
        int[] size = size(p);
        List<Object[]> got = new ArrayList<>();
        for (double n = Math.floor(p.x0); n < p.x1; n++) {   // a view over the 180° line needs a picture from each side
            double a = Math.max(p.x0, n), b = Math.min(p.x1, n + 1);
            int w = (int) Math.round(size[0] * (b - a) / (p.x1 - p.x0));
            if (w < 8) continue;
            MapImagery.Shot s = MapImagery.get(c, a - n, p.y0, b - n, p.y1, w, size[1]);
            if (s == null) { p.failed = true; return false; }
            if (s.s2) usedS2 = true; else usedNasa = true;
            got.add(new Object[]{s.file, a, b, s.s2});
        }
        p.parts.addAll(got);
        return !got.isEmpty();
    }

    private static int[] size(Pic p) {
        int w = 1350;
        return new int[]{w, (int) Math.round(w * (p.y1 - p.y0) / (p.x1 - p.x0))};
    }

    /** Brings the two sources to the same mood: NASA's is a little dark, Sentinel's deserts are almost white. */
    private Paint graded(boolean s2) {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(s2 ? 0.86f : 1.12f);
        m.postConcat(new ColorMatrix(s2 ? new float[]{0.86f, 0, 0, 0, -4, 0, 0.79f, 0, 0, -2, 0, 0, 0.76f, 0, 6, 0, 0, 0, 1, 0}
                : new float[]{1.10f, 0, 0, 0, 2, 0, 1.12f, 0, 0, 9, 0, 0, 1.06f, 0, 9, 0, 0, 0, 1, 0}));
        Paint q = new Paint(Paint.FILTER_BITMAP_FLAG);
        q.setColorFilter(new ColorMatrixColorFilter(m));
        return q;
    }

    private Bitmap bitmap(Pic p) {
        if (p.bmp != null) return p.bmp;
        if (p.parts.isEmpty()) return null;
        int[] z = size(p);
        Bitmap out = Bitmap.createBitmap(z[0], z[1], Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(out);
        double s = z[0] / (p.x1 - p.x0);
        for (Object[] o : p.parts) {
            Bitmap b = MapImagery.load((java.io.File) o[0]);
            if (b == null) { out.recycle(); p.parts.clear(); p.failed = true; return null; }
            k.drawBitmap(b, null, new RectF((float) (((double) o[1] - p.x0) * s), 0, (float) (((double) o[2] - p.x0) * s), z[1]), graded((Boolean) o[3]));
            b.recycle();
        }
        if (p.x1 - p.x0 > MapGeo.km(260, (p.y0 + p.y1) / 2)) borders(k, p.x0, p.y0, s, z[0], z[1], 2.2f, 88);
        // soft edges, so a picture melts into the wider one under it
        Paint e = new Paint();
        e.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        float fx = z[0] * 0.13f, fy = z[1] * 0.11f;
        e.setShader(new LinearGradient(0, 0, z[0], 0, new int[]{0, 0xFF000000, 0xFF000000, 0}, new float[]{0, fx / z[0], 1 - fx / z[0], 1}, Shader.TileMode.CLAMP));
        k.drawRect(0, 0, z[0], z[1], e);
        e.setShader(new LinearGradient(0, 0, 0, z[1], new int[]{p.y0 <= 0 ? 0xFF000000 : 0, 0xFF000000, 0xFF000000, p.y1 >= 1 ? 0xFF000000 : 0},
                new float[]{0, fy / z[1], 1 - fy / z[1], 1}, Shader.TileMode.CLAMP));
        k.drawRect(0, 0, z[0], z[1], e);
        p.bmp = out;
        return out;
    }

    private Bitmap base() {
        if (base != null) return base;
        try (InputStream in = c.getAssets().open("map/world.jpg")) {
            Bitmap b = BitmapFactory.decodeStream(in);
            base = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas k = new Canvas(base);
            k.drawBitmap(b, 0, 0, graded(false));
            borders(k, 0, 0, b.getWidth(), b.getWidth(), b.getHeight(), 1.3f, 70);
            b.recycle();
        } catch (Exception e) {
            base = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
            base.eraseColor(0xFF10344A);
        }
        return base;
    }

    /** Thin borders of every country, drawn once into the picture (not on every frame). */
    private void borders(Canvas k, double left, double top, double s, int w, int h, float width, int alpha) {
        stroke.setPathEffect(null);
        stroke.setColor(0xFFFFFFFF);
        stroke.setAlpha(alpha);
        for (double n = Math.floor(left); n < left + w / s; n++)
            for (MapGeo.Country g : geo.values()) {
                if (g.x1 + n < left || g.x0 + n > left + w / s || g.y1 < top || g.y0 > top + h / s) continue;
                k.save();
                k.translate((float) ((g.x0 + n - left) * s), (float) ((g.y0 - top) * s));
                float m = (float) (s / MapGeo.UNIT);
                k.scale(m, m);
                stroke.setStrokeWidth(width / m);
                k.drawPath(g.line(s > 9000), stroke);
                k.restore();
            }
    }

    // ================================================================== one frame

    private double left, top, scale;   // the camera of the frame being drawn: world → pixels

    /** Screen position of a map point, on the copy of the world nearest the camera. */
    float sx(double lon) { double wx = MapGeo.wx(lon); return px(wx + Math.rint(left + W / scale / 2 - wx)); }
    float sy(double lat) { return py(MapGeo.wy(lat)); }
    void caption(Canvas cv, String s, float x, float y, float a) { if (!s.isEmpty()) words(cv, s, x, y, 34, 0xFFFFFFFF, a); }

    private float px(double wx) { return (float) ((wx - left) * scale); }
    private float py(double wy) { return (float) ((wy - top) * scale); }

    private void aim(Cam k) {
        scale = W / k.w;
        left = k.x - k.w / 2;
        top = k.y - k.w * RATIO / 2;
    }

    void draw(Canvas cv, double t) {
        int i = tl.sceneAt(t);
        Cam k = camera(t);
        aim(k);
        double u = (t - tl.segs.get(i).sceneStart) / flight(i);

        // ---- the map
        Bitmap b = base();
        for (double n = Math.floor(left); n < left + k.w; n++) {
            rect.set(px(n), py(0), px(n + 1), py(1));
            cv.drawBitmap(b, null, rect, full(1));
        }
        List<Pic> show = new ArrayList<>(plans.get(i).pics);
        if (i > 0 && u < 1) for (Pic p : plans.get(i - 1).pics) if (!show.contains(p)) show.add(p);
        show.sort((p, q) -> Double.compare(q.w, p.w));   // the sharpest picture is always on top
        for (Pic p : show) paint(cv, p, k);
        // let go of the pictures that are behind us
        for (Pic p : picCache.values())
            if (p.bmp != null && !plans.get(i).pics.contains(p) && !(i > 0 && u < 1 && plans.get(i - 1).pics.contains(p))) { p.bmp.recycle(); p.bmp = null; }

        // ---- countries that light up
        double[] near = {MapGeo.km(60, k.y), MapGeo.km(260, k.y)};
        float glow = Util.clamp((k.w - near[0]) / (near[1] - near[0]));   // very close there is only the ground
        if (glow > 0) for (String code : colour.keySet()) {
            float a = lit(code, i, t) * glow;
            if (a > 0.004f) country(cv, geo.get(code), colour.get(code), a, k);
        }

        // ---- routes, places, names
        if (i > 0) marks(cv, i - 1, t, 1f - Util.ease((t - tl.segs.get(i).sceneStart) / 0.35));
        marks(cv, i, t, 1f);
    }

    private Paint full(float a) { img.setAlpha((int) (255 * a)); return img; }

    private void paint(Canvas cv, Pic p, Cam k) {
        float a = Util.clamp((Math.log(p.w * 1.75) - Math.log(k.w)) / Math.log(1.75 / 1.07));
        if (a <= 0 || p.x1 < left || p.x0 > left + k.w || p.y1 < top || p.y0 > top + k.w * RATIO) return;
        Bitmap b = bitmap(p);
        if (b == null) return;
        rect.set(px(p.x0), py(p.y0), px(p.x1), py(p.y1));
        cv.drawBitmap(b, null, rect, full(a));
    }

    /** How strongly a country is lit at time t: it comes on after the camera arrives and goes when the story moves on. */
    private float lit(String code, int i, double t) {
        int at = plans.get(i).shot.countries.indexOf(code);
        boolean before = i > 0 && plans.get(i - 1).shot.countries.contains(code);
        double s = tl.segs.get(i).sceneStart;
        if (at >= 0) return before ? 1f : Util.ease((t - s - flight(i) * 0.6 - Math.min(at, 8) * 0.16) / 0.5);
        return before ? 1f - Util.ease((t - s) / 0.5) : 0f;
    }

    private void country(Canvas cv, MapGeo.Country g, int col, float a, Cam k) {
        for (double n = Math.floor(left) - 1; n < left + k.w; n++) {
            if (g.x1 + n < left || g.x0 + n > left + k.w || g.y1 < top || g.y0 > top + k.w * RATIO) continue;
            boolean fine = k.w < 0.1;
            cv.save();
            cv.translate(px(g.x0 + n), py(g.y0));
            float m = (float) (scale / MapGeo.UNIT);
            cv.scale(m, m);
            fill.setColor(col);
            fill.setAlpha((int) (122 * a));
            cv.drawPath(g.fill(fine), fill);
            stroke.setPathEffect(null);
            stroke.setColor(col);
            stroke.setAlpha((int) (105 * a));
            stroke.setStrokeWidth(13 / m);
            cv.drawPath(g.line(fine), stroke);
            stroke.setColor(0xFFFFFFFF);
            stroke.setAlpha((int) (240 * a));
            stroke.setStrokeWidth(3.4f / m);
            cv.drawPath(g.line(fine), stroke);
            cv.restore();
        }
    }

    // ================================================================== routes and names

    private void route(Plan p) {
        List<MapShot.Place> r = p.shot.route;
        int n = r.size();
        if (n < 2) return;
        double[] x = new double[n], y = new double[n];
        double shift = 0;
        for (int i = 0; i < n; i++) {
            x[i] = MapGeo.wx(r.get(i).lon);
            y[i] = MapGeo.wy(r.get(i).lat);
            if (i == 0) shift = Math.rint(p.cam.x - x[0]); else shift = Math.rint(x[i - 1] - x[i]);
            x[i] += shift;
        }
        int per = n == 2 ? 80 : Math.max(8, 160 / n);
        double[] q = new double[((n - 1) * per + 1) * 2];
        int o = 0;
        for (int i = 0; i + 1 < n; i++) for (int s = 0; s < per || (i + 2 == n && s == per); s++) {
            double u = (double) s / per, X, Y;
            if (n == 2) {   // two points: a gentle arc that bends to the north
                double dx = x[1] - x[0], dy = y[1] - y[0], bend = 0.55 * u * (1 - u) * (dx >= 0 ? 1 : -1);
                X = x[0] + dx * u + dy * bend;
                Y = y[0] + dy * u - dx * bend;
            } else {
                X = spline(x[Math.max(0, i - 1)], x[i], x[i + 1], x[Math.min(n - 1, i + 2)], u);
                Y = spline(y[Math.max(0, i - 1)], y[i], y[i + 1], y[Math.min(n - 1, i + 2)], u);
            }
            q[o++] = X;
            q[o++] = Y;
        }
        p.line = q;
        p.len = new double[q.length / 2];
        for (int i = 1; i < p.len.length; i++) p.len[i] = p.len[i - 1] + Math.hypot(q[2 * i] - q[2 * i - 2], q[2 * i + 1] - q[2 * i - 1]);
    }

    /** Catmull-Rom, with a low tension so that a sea route doesn't swing onto land. */
    private static double spline(double a, double b, double c, double d, double u) {
        double m0 = (c - a) * 0.36, m1 = (d - b) * 0.36, u2 = u * u, u3 = u2 * u;
        return (2 * u3 - 3 * u2 + 1) * b + (u3 - 2 * u2 + u) * m0 + (3 * u2 - 2 * u3) * c + (u3 - u2) * m1;
    }

    private void marks(Canvas cv, int i, double t, float a) {
        if (a <= 0.01f) return;
        Plan p = plans.get(i);
        if (p.names == null) names(p);
        double s = tl.segs.get(i).sceneStart, fl = flight(i);
        double len = tl.segs.get(i).sceneEnd - s;
        if (p.line != null) line(cv, p, Util.ease((t - s - fl * 0.7) / Math.max(1.2, Math.min(4.2, (len - fl) * 0.75))), a);
        if (!p.shot.armies.isEmpty()) {
            double march = Util.ease((t - s - fl * 0.75) / Math.max(1.4, (len - fl) * 0.85));
            float in = Util.ease((t - s - fl * 0.55) / 0.45);
            for (int j = 0; j < p.shot.armies.size(); j++) Armies.draw(this, cv, p.shot.armies.get(j), march, in * a, t, j);
        }
        int k = 0;
        for (Name n : p.names) label(cv, n, Util.ease((t - s - fl * 0.8 - 0.16 * k++) / 0.4), a, false, t);
        k = 0;
        for (Name n : p.dots) label(cv, n, Util.ease((t - s - fl * 0.8 - 0.25 * k++) / 0.35), a, true, t);
    }

    private void line(Canvas cv, Plan p, float u, float a) {
        if (u <= 0) return;
        double end = p.len[p.len.length - 1] * u;
        Path q = new Path();
        q.moveTo(px(p.line[0]), py(p.line[1]));
        double hx = p.line[0], hy = p.line[1], ax = 1, ay = 0;
        for (int i = 1; i < p.len.length; i++) {
            double x = p.line[2 * i], y = p.line[2 * i + 1], x0 = p.line[2 * i - 2], y0 = p.line[2 * i - 1];
            boolean stop = p.len[i] >= end;
            double f = stop ? (end - p.len[i - 1]) / Math.max(1e-12, p.len[i] - p.len[i - 1]) : 1;
            hx = x0 + (x - x0) * f;
            hy = y0 + (y - y0) * f;
            if (Math.hypot(x - x0, y - y0) > 0) { ax = x - x0; ay = y - y0; }
            q.lineTo(px(hx), py(hy));
            if (stop) break;
        }
        stroke.setPathEffect(null);
        stroke.setColor(0xFF000000);
        stroke.setAlpha((int) (110 * a));
        stroke.setStrokeWidth(15);
        cv.drawPath(q, stroke);
        stroke.setColor(YELLOW);
        stroke.setAlpha((int) (255 * a));
        stroke.setStrokeWidth(8);
        stroke.setPathEffect(new DashPathEffect(new float[]{24, 19}, 0));
        cv.drawPath(q, stroke);
        stroke.setPathEffect(null);
        icon(cv, p.shot.icon, px(hx), py(hy), (float) Math.toDegrees(Math.atan2(ay, ax)), a * Util.clamp(u * 12));
    }

    /** What travels along the line, seen from above, pointing where it goes. */
    private void icon(Canvas cv, String kind, float x, float y, float deg, float a) {
        int al = (int) (255 * a);
        cv.save();
        cv.translate(x, y);
        cv.rotate(deg);
        Path b = new Path();
        if (kind.equals("ship")) {
            b.moveTo(46, 0); b.quadTo(30, -17, 8, -17); b.lineTo(-42, -14); b.lineTo(-42, 14); b.lineTo(8, 17); b.quadTo(30, 17, 46, 0); b.close();
        } else if (kind.equals("plane")) {
            b.moveTo(48, 0); b.quadTo(42, -7, 28, -7); b.lineTo(12, -7); b.lineTo(-12, -46); b.lineTo(-23, -46); b.lineTo(-10, -7); b.lineTo(-32, -6);
            b.lineTo(-42, -19); b.lineTo(-49, -19); b.lineTo(-43, 0); b.lineTo(-49, 19); b.lineTo(-42, 19); b.lineTo(-32, 6); b.lineTo(-10, 7);
            b.lineTo(-23, 46); b.lineTo(-12, 46); b.lineTo(12, 7); b.lineTo(28, 7); b.quadTo(42, 7, 48, 0); b.close();
        } else if (kind.equals("car")) {
            b.addRoundRect(new RectF(-34, -17, 34, 17), 12, 12, Path.Direction.CW);
        } else {
            b.addCircle(0, 0, 15, Path.Direction.CW);
        }
        stroke.setColor(0xFF10131A);
        stroke.setAlpha(al);
        stroke.setStrokeWidth(9);
        cv.drawPath(b, stroke);
        fill.setColor(0xFFFFFFFF);
        fill.setAlpha(al);
        cv.drawPath(b, fill);
        if (kind.equals("ship")) {
            int[] box = {0xFFE4483F, 0xFF2F6FD6, 0xFFF0A02C, 0xFF2FA866, 0xFFE4483F, 0xFF2F6FD6};
            for (int i = 0; i < 6; i++) { fill.setColor(box[i]); fill.setAlpha(al); cv.drawRect(-24 + i * 8, -10, -17 + i * 8, 10, fill); }
            fill.setColor(0xFF39404D); fill.setAlpha(al); cv.drawRect(-37, -9, -28, 9, fill);
        } else if (kind.equals("car")) {
            fill.setColor(0xFF39404D); fill.setAlpha(al);
            cv.drawRect(6, -12, 17, 12, fill); cv.drawRect(-24, -11, -16, 11, fill);
        }
        cv.restore();
    }

    private void label(Canvas cv, Name n, float in, float a, boolean dot, double t) {
        if (in <= 0) return;
        double k = Math.rint(left + W / scale / 2 - n.wx);
        float x = px(n.wx + k), y = py(n.wy);
        if (x < -500 || x > W + 500 || y < -300 || y > H + 300) return;
        a *= in;
        if (dot) {
            float ring = (float) ((t * 0.8) % 1);
            stroke.setPathEffect(null);
            stroke.setColor(YELLOW);
            stroke.setAlpha((int) (220 * a * (1 - ring)));
            stroke.setStrokeWidth(5);
            cv.drawCircle(x, y, 14 + 34 * ring, stroke);
            fill.setColor(0xFF10131A);
            fill.setAlpha((int) (255 * a));
            cv.drawCircle(x, y, 16 * in, fill);
            fill.setColor(YELLOW);
            fill.setAlpha((int) (255 * a));
            cv.drawCircle(x, y, 11 * in, fill);
        }
        if (n.text.isEmpty()) return;
        cv.save();
        cv.translate(x + n.dx, y + n.dy);
        float z = 0.7f + 0.3f * in;
        cv.scale(z, z);
        words(cv, n.text, 0, 0, n.size, 0xFFFFFFFF, a);
        cv.restore();
    }

    /** One line of text centred on x,y with a dark edge, readable over any ground. */
    private void words(Canvas cv, String s, float x, float y, float size, int col, float a) {
        text.setTextSize(size);
        float by = y - (text.ascent() + text.descent()) / 2;
        text.setStyle(Paint.Style.STROKE);
        text.setStrokeJoin(Paint.Join.ROUND);
        text.setStrokeWidth(size * 0.17f);
        text.setColor(0xFF0B0E14);
        text.setAlpha((int) (215 * a));
        cv.drawText(s, x, by, text);
        text.setStyle(Paint.Style.FILL);
        text.setColor(col);
        text.setAlpha((int) (255 * a));
        cv.drawText(s, x, by, text);
    }

    private float wide(String s, float size) { text.setTextSize(size); return text.measureText(s); }

    /** Chooses where every name goes, once per scene, in the view the camera settles on: inside its country, nothing overlapping. */
    private void names(Plan p) {
        double sl = left, st = top, ss = scale;
        aim(p.cam);
        p.names = new ArrayList<>();
        p.dots = new ArrayList<>();
        List<RectF> taken = new ArrayList<>();
        for (MapShot.Place q : p.shot.places) {
            Name n = new Name();
            n.text = q.name;
            n.wx = MapGeo.wx(q.lon);
            n.wx += Math.rint(p.cam.x - n.wx);
            n.wy = MapGeo.wy(q.lat);
            n.size = 46;
            p.dots.add(n);
            float x = px(n.wx), y = py(n.wy);
            taken.add(new RectF(x - 22, y - 22, x + 22, y + 22));
        }
        for (Name n : p.dots) {
            if (n.text.isEmpty()) continue;
            float hw = wide(n.text, n.size) / 2 + 8, x = px(n.wx), y = py(n.wy);
            float[][] tries = {{0, 54}, {0, -56}, {hw + 26, 0}, {-hw - 26, 0}, {hw * 0.8f, 58}, {-hw * 0.8f, 58}, {hw * 0.8f, -60}, {-hw * 0.8f, -60}};
            float best = 1e9f;
            RectF br = null;
            for (int k = 0; k < tries.length; k++) {
                RectF r = new RectF(x + tries[k][0] - hw, y + tries[k][1] - 30, x + tries[k][0] + hw, y + tries[k][1] + 30);
                float cost = k * 60 + overlap(r, taken) * 3 + out(r) * 40;
                if (cost < best) { best = cost; br = r; }
            }
            // keep the name on the screen
            br.offset(Math.max(0, LABEL_LEFT - br.left) - Math.max(0, br.right - LABEL_RIGHT), 0);
            n.dx = br.centerX() - x;
            n.dy = br.centerY() - y;
            taken.add(padded(br));
        }
        List<MapGeo.Country> cs = new ArrayList<>();
        for (String k : p.shot.countries) if (geo.get(k) != null) cs.add(geo.get(k));
        boolean show = cs.size() <= 7 && !p.shot.zoom.equals("city") && !p.shot.zoom.equals("close");
        if (show) for (MapGeo.Country g : cs) {
            String s = g.name(pr.rtl());
            if (!pr.rtl()) s = s.toUpperCase(Locale.US);
            double k = Math.rint(p.cam.x - (g.mx0 + g.mx1) / 2);
            // the part of the country you can see
            List<float[]> in = new ArrayList<>();
            float ax = 0, ay = 0, lo = 1e9f, hi = -1e9f;
            for (float y = LABEL_TOP; y <= LABEL_BOTTOM; y += 26) for (float x = LABEL_LEFT + 20; x <= LABEL_RIGHT; x += 26) {
                if (!g.contains(left + x / scale - k, top + y / scale)) continue;
                in.add(new float[]{x, y});
                ax += x; ay += y;
                lo = Math.min(lo, x); hi = Math.max(hi, x);
            }
            Name n = new Name();
            n.text = s;
            float x, y;
            if (in.isEmpty()) {
                x = px(g.lx + k);
                y = py(g.ly);
                if (x < 0 || x > W || y < 300 || y > LABEL_BOTTOM + 60) continue;
                n.size = 40;
                in.add(new float[]{x, y});
                ax = x; ay = y; lo = x; hi = x;
            }
            ax /= in.size();
            ay /= in.size();
            float size = 88;
            while (size > 40 && wide(s, size) > Math.max(120, (hi - lo) * 0.78f)) size -= 4;
            n.size = size;
            float hw = wide(s, size) / 2 + 10, hh = size * 0.62f, best = 1e9f;
            RectF br = null;
            float bx = ax, by = ay;
            for (float[] q : in) for (int up = 0; up < 5; up++) {
                float cx = Math.max(LABEL_LEFT + hw, Math.min(LABEL_RIGHT - hw, q[0]));
                float cy = q[1] + (up == 0 ? 0 : up == 1 ? -size * 1.1f : up == 2 ? size * 1.1f : up == 3 ? -size * 2.2f : size * 2.2f);
                if (hw * 2 > LABEL_RIGHT - LABEL_LEFT) cx = (LABEL_LEFT + LABEL_RIGHT) / 2;
                RectF r = new RectF(cx - hw, cy - hh, cx + hw, cy + hh);
                float cost = (float) Math.hypot(cx - ax, cy - ay) + overlap(r, taken) * 4 + (up == 0 ? 0 : up < 3 ? 70 : 130) + out(r) * 40;
                if (cost < best) { best = cost; br = r; bx = cx; by = cy; }
            }
            n.wx = left + bx / scale;
            n.wy = top + by / scale;
            taken.add(padded(br));
            p.names.add(n);
        }
        left = sl;
        top = st;
        scale = ss;
    }

    private static RectF padded(RectF r) { return new RectF(r.left - 8, r.top - 14, r.right + 8, r.bottom + 14); }

    private static float overlap(RectF r, List<RectF> taken) {
        float sum = 0;
        for (RectF o : taken) {
            float w = Math.min(r.right, o.right) - Math.max(r.left, o.left), h = Math.min(r.bottom, o.bottom) - Math.max(r.top, o.top);
            if (w > 0 && h > 0) sum += 140 + Math.min(w, h) * 8;
        }
        return sum;
    }

    private static float out(RectF r) {
        return Math.max(0, LABEL_LEFT - r.left) + Math.max(0, r.right - LABEL_RIGHT) + Math.max(0, LABEL_TOP - 60 - r.top) + Math.max(0, r.bottom - LABEL_BOTTOM - 40);
    }

    // ================================================================== the words of the story

    private float capSize;
    private final HashMap<String, StaticLayout[]> layouts = new HashMap<>();
    private static final Pattern NUMBER = Pattern.compile("^([^0-9]*)([0-9][0-9,.]*)(.*)$");

    void drawWords(Canvas cv, double t) {
        int i = tl.sceneAt(t);
        Timeline.Seg s = tl.segs.get(i);
        float cx = Renderer.CX;
        if (!pr.label.isEmpty()) {
            float z = 50;
            while (z > 28 && wide(pr.label, z) > 860) z -= 2;
            words(cv, pr.label, cx, 176, z, YELLOW, Util.ease(t / 0.4));
        }
        stat(cv, i, t);

        Timeline.Phrase ph = null;
        for (Timeline.Phrase p : s.phrases) if (t >= p.showStart && t <= p.showEnd) ph = p;
        if (ph != null) {
            if (capSize == 0) {
                capSize = 80;
                for (Timeline.Seg g : tl.segs) for (Timeline.Phrase p : g.phrases)
                    while (capSize > 50 && caption(p.text, capSize, -1)[0].getLineCount() > 2) capSize -= 4;
            }
            String[] w = ph.text.split(" ");
            double sum = 0, at = (t - ph.start) / Math.max(0.2, ph.end - ph.start), acc = 0;
            for (String x : w) sum += x.length() + 1;
            int on = 0;
            for (int k = 0; k < w.length; k++) { if (at >= acc / sum) on = k; acc += w[k].length() + 1; }
            StaticLayout[] l = caption(ph.text, capSize, on);
            float in = Util.ease((t - ph.showStart) / 0.14), z = 0.9f + 0.1f * in;
            cv.save();
            cv.translate(cx, H * 0.70f);
            cv.scale(z, z);
            cv.translate(-l[0].getWidth() / 2f, -l[0].getHeight() / 2f);
            l[0].draw(cv);
            l[1].draw(cv);
            cv.restore();
        }

        if (!handle.isEmpty()) words(cv, handle, cx, H * 0.785f, 32, 0xFFFFFFFF, 0.7f);
        String by = credit(true);
        if (!by.isEmpty()) words(cv, by, cx, H * 0.812f, 21, 0xFFFFFFFF, 0.62f);
    }

    /** {dark edge, letters}: the word being read is yellow. */
    private StaticLayout[] caption(String s, float size, int on) {
        String key = s + "|" + size + "|" + on;
        StaticLayout[] l = layouts.get(key);
        if (l != null) return l;
        if (layouts.size() > 300) layouts.clear();
        l = new StaticLayout[2];
        for (int k = 0; k < 2; k++) {
            TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
            p.setTypeface(tf);
            p.setTextSize(size);
            CharSequence q = s;
            if (k == 0) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setStrokeWidth(size * 0.19f);
                p.setColor(0xE60B0E14);
            } else {
                p.setColor(0xFFFFFFFF);
                if (on >= 0) {
                    int from = 0;
                    for (int j = 0; j < on; j++) from = s.indexOf(' ', from) + 1;
                    int to = s.indexOf(' ', from);
                    SpannableString sp = new SpannableString(s);
                    sp.setSpan(new ForegroundColorSpan(YELLOW), from, to < 0 ? s.length() : to, 0);
                    q = sp;
                }
            }
            Paint.FontMetrics fm = p.getFontMetrics();
            float gap = Math.min(1.1f, (pr.rtl() ? 1.3f : 1.5f) * size / Math.max(1f, fm.bottom - fm.top));   // some Arabic fonts leave very wide gaps
            l[k] = StaticLayout.Builder.obtain(q, 0, q.length(), p, 880)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setTextDirection(pr.rtl() ? TextDirectionHeuristics.FIRSTSTRONG_RTL : TextDirectionHeuristics.FIRSTSTRONG_LTR)
                    .setLineSpacing(0, gap).setIncludePad(true).build();
        }
        layouts.put(key, l);
        return l;
    }

    /** The scene's big number on a dark card; a number counts up to its value. */
    private void stat(Canvas cv, int i, double t) {
        Project.Scene sc = pr.scenes.get(i);
        if (sc.big.isEmpty()) return;
        Timeline.Seg s = tl.segs.get(i);
        double t0 = s.sceneStart + flight(i) * 0.6;
        float in = Util.ease((t - t0) / 0.35), a = in * (1f - Util.ease((t - (s.sceneEnd - 0.22)) / 0.2));
        if (a <= 0.01f) return;
        String v = count(sc.big, Util.ease((t - t0) / 1.2)), sub = sc.map.statLabel;
        float z = 84, z2 = 36;
        while (z > 40 && wide(sc.big, z) > 760) z -= 4;
        while (z2 > 24 && wide(sub, z2) > 760) z2 -= 2;
        float w = Math.max(wide(sc.big, z), sub.isEmpty() ? 0 : wide(sub, z2)) + 84, h = z * 1.3f + (sub.isEmpty() ? 18 : z2 * 1.5f + 26);
        float cx = Renderer.CX, y = 228;
        cv.save();
        cv.translate(0, -26 * (1 - in));
        rect.set(cx - w / 2, y, cx + w / 2, y + h);
        fill.setColor(0xFF0B0E14);
        fill.setAlpha((int) (208 * a));
        cv.drawRoundRect(rect, 26, 26, fill);
        plain(cv, v, cx, y + 9 + z * 0.65f, z, 0xFFFFFFFF, a);
        if (!sub.isEmpty()) plain(cv, sub, cx, y + 12 + z * 1.3f + z2 * 0.7f, z2, YELLOW, a);
        cv.restore();
    }

    private void plain(Canvas cv, String s, float x, float y, float size, int col, float a) {
        text.setTextSize(size);
        text.setStyle(Paint.Style.FILL);
        text.setColor(col);
        text.setAlpha((int) (255 * a));
        cv.drawText(s, x, y - (text.ascent() + text.descent()) / 2, text);
    }

    /** "$9.6B" counts up; years, scores, dates and ranges are shown as they are. */
    static String count(String v, float u) {
        if (u >= 1) return v;
        Matcher m = NUMBER.matcher(v);
        if (!m.matches()) return v;
        String num = m.group(2), rest = m.group(3);
        if (rest.matches(".*[0-9].*") || num.endsWith(".") || num.endsWith(",")) return v;
        boolean commas = num.contains(",");
        if (commas && !num.matches("[0-9]{1,3}(,[0-9]{3})+(\\.[0-9]+)?")) return v;
        String raw = num.replace(",", "");
        if (raw.indexOf('.') != raw.lastIndexOf('.')) return v;
        int dec = raw.contains(".") ? raw.length() - raw.indexOf('.') - 1 : 0;
        double x;
        try { x = Double.parseDouble(raw); } catch (NumberFormatException e) { return v; }
        if (dec == 0 && !commas && raw.length() == 4) return v;   // a year
        return m.group(1) + String.format(Locale.US, (commas ? "%,." : "%.") + dec + "f", x * u) + rest;
    }

    // ================================================================== credits

    /** Who made the satellite pictures: short for the screen, full for the description. */
    private String credit(boolean brief) {
        if (brief) return usedS2 ? "Sentinel-2 cloudless by EOX · Copernicus 2016–17" + (usedNasa ? " · NASA" : "") : "NASA Blue Marble";
        return "";
    }

    List<String> credits() {
        List<String> l = new ArrayList<>();
        if (usedS2) l.add(MapImagery.CREDIT_S2);
        l.add(MapImagery.CREDIT_NASA);
        return l;
    }

    void release() {
        for (Pic p : picCache.values()) if (p.bmp != null) { p.bmp.recycle(); p.bmp = null; }
        if (base != null) { base.recycle(); base = null; }
    }

    interface Shown { boolean on(int scene, Bitmap frame); }

    /** One finished frame of each scene, for the review screen: exactly what the video shows. Stops when `shown` returns false. */
    static void previews(Context c, Project pr, List<Integer> scenes, int width, Shown shown) throws Exception {
        Timeline tl = Generator.plan(pr);
        MapStage m = new MapStage(c, pr, tl, pr.mapFont(), Prefs.s(c, Prefs.HANDLE));
        try {
            for (int i : scenes) {
                for (Pic p : m.plans.get(i).pics) m.fetch(p);
                Bitmap b = Bitmap.createBitmap(width, width * H / W, Bitmap.Config.ARGB_8888);
                Canvas k = new Canvas(b);
                k.scale((float) width / W, (float) width / W);
                Timeline.Seg s = tl.segs.get(i);
                double t = Math.max(s.sceneStart + m.flight(i) + 0.1, s.sceneEnd - 0.6);
                m.draw(k, t);
                m.drawWords(k, t);
                if (!shown.on(i, b)) return;
            }
        } finally {
            m.release();
        }
    }
}
