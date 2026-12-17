package app.studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;

import org.json.JSONObject;

/**
 * Where things sit in a video frame, chosen by you (the same in every section except the Quran):
 * all the words moved together (dx, dy), and the picture: how much of the screen it covers (area), how close
 * (zoom) and which part of it shows (panX, panY). Saved per section.
 */
public final class Layout {
    /** Words: how far they move, in layout units of a 1080-wide frame. */
    public float dx, dy;
    /** Picture: share of the screen height it covers from the top (0.35..1), zoom (1..3), which part shows (-1..1). */
    public float area = 1f, zoom = 1f, panX, panY;

    public Layout copy() {
        Layout l = new Layout();
        l.dx = dx; l.dy = dy; l.area = area; l.zoom = zoom; l.panX = panX; l.panY = panY;
        return l;
    }

    public boolean plainPicture() { return area >= 0.999f && zoom <= 1.001f && Math.abs(panX) < 0.001f && Math.abs(panY) < 0.001f; }

    public boolean plain() { return plainPicture() && Math.abs(dx) < 0.5f && Math.abs(dy) < 0.5f; }

    public static Layout load(Context c, String section) {
        Layout l = new Layout();
        try {
            JSONObject o = new JSONObject(Prefs.s(c, "lay_" + section, "{}"));
            l.dx = (float) o.optDouble("dx", 0); l.dy = (float) o.optDouble("dy", 0);
            l.area = (float) o.optDouble("area", 1); l.zoom = (float) o.optDouble("zoom", 1);
            l.panX = (float) o.optDouble("px", 0); l.panY = (float) o.optDouble("py", 0);
        } catch (Exception ignored) { }
        return l;
    }

    public void save(Context c, String section) {
        try {
            Prefs.put(c, "lay_" + section, new JSONObject().put("dx", dx).put("dy", dy).put("area", area).put("zoom", zoom)
                    .put("px", panX).put("py", panY).toString());
        } catch (Exception ignored) { }
    }

    /** Ask to place things before every video in this section (on unless you turn it off). */
    public static boolean askEachTime(Context c, String section) { return !Prefs.s(c, "lay_ask_" + section, "yes").equals("no"); }

    public static void setAskEachTime(Context c, String section, boolean on) { Prefs.put(c, "lay_ask_" + section, on ? "yes" : "no"); }

    // ================================================================== drawing

    /** Something that paints the background of a frame (full size, as it would be without any layout). */
    public interface Painter { void paint(Canvas c); }

    /**
     * Draws a section's background with the chosen picture layout. The frame is always filled: outside the picture's
     * area you see a soft, darkened blur of the same picture, never an empty strip.
     */
    public static final class Compositor {
        private final int W, H;
        private Bitmap off, small;
        private final Paint fp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Matrix m = new Matrix();

        public Compositor(int w, int h) { W = w; H = h; }

        public void draw(Canvas c, Layout L, Painter p) {
            if (L == null || L.plainPicture()) { p.paint(c); return; }
            if (off == null) off = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            off.eraseColor(0xFF000000);
            p.paint(new Canvas(off));
            compose(c, off, L, W, H, this);
        }

        Bitmap smallOf(Bitmap src) {
            if (small == null) small = Bitmap.createBitmap(Math.max(8, W / 24), Math.max(8, H / 24), Bitmap.Config.ARGB_8888);
            new Canvas(small).drawBitmap(src, null, new Rect(0, 0, small.getWidth(), small.getHeight()), fp);
            return small;
        }

        public void release() {
            if (off != null) off.recycle();
            if (small != null) small.recycle();
            off = small = null;
        }
    }

    /** Puts a full background picture into the frame with the layout (also used by the editor's live view). */
    static void compose(Canvas c, Bitmap bg, Layout L, int W, int H, Compositor comp) {
        Paint fp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        // 1. the whole frame: a soft, darker blur of the picture (so there is never an empty strip)
        Bitmap s = comp != null ? comp.smallOf(bg) : Bitmap.createScaledBitmap(bg, Math.max(8, W / 24), Math.max(8, H / 24), true);
        c.drawBitmap(s, null, new Rect(0, 0, W, H), fp);
        c.drawColor(0x73000000);
        // 2. the picture in its area, zoomed and moved
        float areaH = H * Math.max(0.3f, Math.min(1f, L.area));
        float z = Math.max(1f, L.zoom);
        float scale = Math.max(W / (float) bg.getWidth(), areaH / (float) bg.getHeight()) * z;
        float dw = bg.getWidth() * scale, dh = bg.getHeight() * scale;
        float mx = (dw - W) / 2f, my = (dh - areaH) / 2f;
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate(-(dw - W) / 2f + Math.max(-1, Math.min(1, L.panX)) * mx, -(dh - areaH) / 2f + Math.max(-1, Math.min(1, L.panY)) * my);
        c.save();
        c.clipRect(0, 0, W, areaH);
        c.drawBitmap(bg, m, fp);
        c.restore();
        // 3. a soft edge where the picture ends
        if (areaH < H - 1) {
            Paint e = new Paint();
            float fade = H * 0.06f;
            e.setShader(new LinearGradient(0, areaH - fade, 0, areaH + fade * 0.4f, 0x00000000, 0x99000000, Shader.TileMode.CLAMP));
            c.drawRect(0, areaH - fade, W, areaH + fade * 0.4f, e);
        }
        if (comp == null && s != bg) s.recycle();
    }

    /** Moves the canvas for the words. S = output pixels per layout unit. */
    public static void applyText(Canvas c, Layout L, float S) {
        if (L != null) c.translate(L.dx * S, L.dy * S);
    }
}
