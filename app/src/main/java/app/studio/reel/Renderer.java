package app.studio.reel;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristic;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;

import java.util.HashMap;
import java.util.Random;

/** Draws one frame (1080x1920) of the Short at time t. Everything is drawn in code, so it is all original. */
final class Renderer {
    static final int W = 1080, H = 1920;
    static final float MAX_W = W * 0.76f;   // keep text clear of the Shorts buttons on the right
    static final float CX = W * 0.48f;

    private final Look look;
    private final Timeline tl;
    private final Project pr;
    private final String handle;
    private final Typeface tf;
    private final TextDirectionHeuristic dir;
    private final float capSize;
    private final Random rnd;
    private final Bg[] bgs;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vignetteDark = new Paint(), vignetteLight = new Paint();
    private final Paint grain = new Paint();
    private final android.graphics.Matrix grainM = new android.graphics.Matrix();
    private final Paint layerPaint = new Paint();
    private final RectF rect = new RectF();
    private final HashMap<String, StaticLayout> cache = new HashMap<>();

    Renderer(Context c, Look look, Timeline tl, Project pr, String handle) {
        this.look = look;
        this.tl = tl;
        this.pr = pr;
        this.handle = handle == null ? "" : handle.trim();
        this.rnd = new Random(look.seed);
        Typeface t = loadFont(c, look.font);
        this.tf = t == null ? Typeface.DEFAULT_BOLD : t;
        this.dir = pr.rtl() ? TextDirectionHeuristics.FIRSTSTRONG_RTL : TextDirectionHeuristics.FIRSTSTRONG_LTR;
        this.bgs = new Bg[look.scenes.size()];
        buildOverlays();
        this.capSize = pickCaptionSize();
    }

    /** "a:File.ttf[:wght]" is a font in assets; "s:family[:bold]" is a system font. */
    static Typeface loadFont(Context c, String spec) {
        if (spec == null || spec.isEmpty()) return null;
        try {
            String[] p = spec.split(":");
            if (p[0].equals("s")) {
                return Typeface.create(p[1], p.length > 2 && p[2].equals("bold") ? Typeface.BOLD : Typeface.NORMAL);
            }
            String path = "fonts/" + p[1];
            if (p.length > 2) {
                return new Typeface.Builder(c.getAssets(), path).setFontVariationSettings("'wght' " + p[2]).build();
            }
            return Typeface.createFromAsset(c.getAssets(), path);
        } catch (Exception e) {
            return null;
        }
    }

    private void buildOverlays() {
        vignetteDark.setShader(new RadialGradient(W / 2f, H * 0.46f, H * 0.78f,
                new int[]{0x00000000, 0x00000000, 0xA0000000}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        vignetteLight.setShader(new RadialGradient(W / 2f, H * 0.46f, H * 0.78f,
                new int[]{0x00000000, 0x00000000, 0x55301E0E}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        Bitmap noise = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
        int[] px = new int[160 * 160];
        for (int i = 0; i < px.length; i++) {
            int g = rnd.nextInt(256);
            px[i] = Color.argb(255, g, g, g);
        }
        noise.setPixels(px, 0, 160, 0, 0, 160, 160);
        grain.setShader(new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        grain.setAlpha(16);
        grain.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.OVERLAY));
    }

    /** One caption size for the whole video, the largest at which every phrase fits in three lines. */
    private float pickCaptionSize() {
        float max = 92 * look.fontScale, min = 52 * look.fontScale;
        float size = max;
        for (Timeline.Seg s : tl.segs) {
            for (Timeline.Phrase p : s.phrases) {
                float sz = max;
                while (sz > min && lineCount(p.text, sz) > 3) sz -= 4;
                size = Math.min(size, sz);
            }
        }
        return size;
    }

    private int lineCount(String text, float size) {
        return makeLayout(text, size, Color.WHITE, MAX_W, 1.22f, false).getLineCount();
    }

    // ------------------------------------------------------------------ frame

    /** Where things sit (Studio's place-things screen); null = as designed. */
    app.studio.Layout lay;
    /** 0 = the whole frame, 1 = only the background, 2 = only the words (for the place-things screen). */
    int part = 0;
    private app.studio.Layout.Compositor comp;
    /** Map videos: the map and its words replace the scene backgrounds and captions. */
    MapStage map;

    void draw(Canvas c, double t) {
        if (part != 2) {
            if (comp == null) comp = new app.studio.Layout.Compositor(W, H);
            comp.draw(c, lay, cc -> drawBgPart(cc, t));
        }
        if (part == 1) return;
        if (map != null) {
            c.save();
            app.studio.Layout.applyText(c, lay, W / 1080f);
            map.drawWords(c, t);
            c.restore();
            return;
        }
        int n = look.scenes.size();
        int idx = Math.min(n - 1, tl.sceneAt(t + 0.2));
        c.save();
        app.studio.Layout.applyText(c, lay, W / 1080f);
        drawFgPart(c, t, idx, n);
        c.restore();
    }

    private void drawBgPart(Canvas c, double t) {
        if (map != null) { map.draw(c, t); return; }
        int n = look.scenes.size();
        int idx = Math.min(n - 1, tl.sceneAt(t + 0.2));
        Timeline.Seg cur = tl.segs.get(idx);
        float a = idx == 0 ? 1f : Util.clamp((t - (cur.sceneStart - 0.2)) / 0.4);

        if (a < 1f) {
            bg(idx - 1).draw(c, t, progress(idx - 1, t));
            int save = c.saveLayerAlpha(0, 0, W, H, (int) (255 * Util.ease(a)));
            bg(idx).draw(c, t, progress(idx, t));
            c.restoreToCount(save);
        } else {
            bg(idx).draw(c, t, progress(idx, t));
        }
        for (int i = 0; i < idx - 1; i++) if (bgs[i] != null) { bgs[i].dispose(); bgs[i] = null; }

        boolean light = bg(idx).light();
        c.drawRect(0, 0, W, H, light ? vignetteLight : vignetteDark);
        grainM.setTranslate(rnd.nextInt(160), rnd.nextInt(160));
        grain.getShader().setLocalMatrix(grainM);
        c.drawRect(0, 0, W, H, grain);

    }

    private void drawFgPart(Canvas c, double t, int idx, int n) {
        Look.Scene lk = look.scenes.get(idx);
        if (pr.type.equals("quote") && pr.layout == 3 && lk.photoPath != null && !lk.photoPath.isEmpty() && splitPhoto(lk) != null) {
            drawCard(c, t, lk);
            drawHandle(c, t, lk);
            return;
        }
        if (pr.type.equals("quote") && pr.layout == 2 && lk.photoPath != null && !lk.photoPath.isEmpty() && splitPhoto(lk) != null) {
            drawSplit(c, t, lk);
            drawHandle(c, t, lk);
            return;
        }
        if (pr.type.equals("quote")) {
            if (lk.style == Look.PHOTO) c.drawRect(0, 0, W, H, quoteShade());   // gradient for the top layout, flat shade for the centred one
            drawQuote(c, t, lk);
            drawHandle(c, t, lk);
            drawMusicCredit(c, t, lk);
            return;
        }
        drawTop(c, t, idx, lk);
        for (int i = Math.max(0, idx - 1); i < Math.min(n, idx + 2); i++) drawBig(c, t, i);
        drawCaption(c, t, idx);
        drawHandle(c, t, lk);
        drawMusicCredit(c, t, lk);
    }

    private Bg bg(int i) {
        if (bgs[i] == null) bgs[i] = new Bg(look.scenes.get(i));
        return bgs[i];
    }

    private double progress(int i, double t) {
        Timeline.Seg s = tl.segs.get(i);
        return Util.clamp((t - s.sceneStart) / Math.max(0.1, s.sceneEnd - s.sceneStart));
    }

    // ------------------------------------------------------------------ text

    private StaticLayout makeLayout(String text, float size, int color, float width, float spacing, boolean shadow) {
        String k = text + "|" + size + "|" + color + "|" + width + "|" + shadow;
        StaticLayout l = cache.get(k);
        if (l != null) return l;
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        tp.setTypeface(tf);
        tp.setTextSize(size);
        tp.setColor(color);
        if (shadow) tp.setShadowLayer(12f, 0, 4f, 0xB0000000);
        l = StaticLayout.Builder.obtain(text, 0, text.length(), tp, (int) width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(dir)
                .setLineSpacing(0, spacing)
                .setIncludePad(true)
                .build();
        if (cache.size() > 400) cache.clear();
        cache.put(k, l);
        return l;
    }

    /** Biggest size (down to min) at which the text fits in `maxLines` lines. */
    private StaticLayout fit(String text, float max, float min, int maxLines, int color, float spacing) {
        float sz = max;
        StaticLayout l = makeLayout(text, sz, color, MAX_W, spacing, true);
        while (sz > min && l.getLineCount() > maxLines) {
            sz -= 6;
            l = makeLayout(text, sz, color, MAX_W, spacing, true);
        }
        return l;
    }

    /** Draws a layout centred horizontally at CX with its top at `top`. */
    private void blit(Canvas c, StaticLayout l, float top, float alpha, float scale, float dy) {
        if (alpha <= 0.001f) return;
        float x = CX - l.getWidth() / 2f;
        float h = l.getHeight();
        layerPaint.setAlpha((int) (255 * Util.clamp(alpha)));
        int save = c.saveLayer(x - 40, top - 40 + dy, x + l.getWidth() + 40, top + h + 40 + dy, layerPaint);
        c.translate(0, dy);
        if (scale != 1f) c.scale(scale, scale, CX, top + h / 2f);
        c.translate(x, top);
        l.draw(c);
        c.restoreToCount(save);
    }

    private void drawTop(Canvas c, double t, int idx, Look.Scene lk) {
        int n = tl.segs.size();
        // progress segments
        float left = 70, right = W - 70, gap = 8;
        float segW = (right - left - gap * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            float x0 = left + i * (segW + gap);
            fill.setColor(Bg.wa(lk.text, 70));
            rect.set(x0, 150, x0 + segW, 158);
            c.drawRoundRect(rect, 4, 4, fill);
            double pgs = i < idx ? 1 : i == idx ? progress(i, t) : 0;
            if (pgs > 0) {
                fill.setColor(Bg.wa(lk.accent, 230));
                rect.set(x0, 150, x0 + (float) (segW * pgs), 158);
                c.drawRoundRect(rect, 4, 4, fill);
            }
        }
        if (!pr.label.isEmpty()) {
            StaticLayout l = fit(pr.label, 48 * look.fontScale, 30, 1, lk.accent, 1.1f);
            blit(c, l, 190, 1f, 1f, 0);
        }
    }

    private void drawBig(Canvas c, double t, int i) {
        Project.Scene sc = pr.scenes.get(i);
        if (sc.big.isEmpty()) return;
        Timeline.Seg s = tl.segs.get(i);
        double in = (t - (s.sceneStart + 0.12)) / 0.4;
        double out = (t - (s.sceneEnd - 0.2)) / 0.25;
        if (in <= 0 || out >= 1) return;
        float alpha = Util.ease(in) * (1f - Util.ease(out));
        Look.Scene lk = look.scenes.get(i);
        StaticLayout l = fit(sc.big, 190 * look.fontScale, 70, 2, lk.accent, 1.05f);
        float top = H * 0.30f - l.getHeight() / 2f;
        float scale = 0.8f + 0.2f * Util.ease(in * 1.1);
        blit(c, l, top, alpha, scale, 0);
        // accent bar under it
        float bw = 170 * Util.ease(in * 1.2);
        fill.setColor(Bg.wa(lk.text, (int) (200 * alpha)));
        float by = top + l.getHeight() + 8;
        rect.set(CX - bw / 2, by, CX + bw / 2, by + 8);
        c.drawRoundRect(rect, 4, 4, fill);
    }

    private void drawCaption(Canvas c, double t, int idx) {
        Timeline.Seg s = tl.segs.get(idx);
        Timeline.Phrase ph = null;
        for (Timeline.Phrase p : s.phrases) if (t >= p.showStart && t <= p.showEnd) ph = p;
        if (ph == null) return;
        Look.Scene lk = look.scenes.get(idx);
        StaticLayout l = makeLayout(ph.text, capSize, lk.text, MAX_W, 1.22f, !lk.light());
        float top = H * look.captionY - l.getHeight() / 2f;
        double in = (t - ph.showStart) / 0.16;
        float a = 0.3f + 0.7f * Util.ease(in);
        boolean last = ph == s.phrases.get(s.phrases.size() - 1);
        if (last) a *= 1f - Util.ease((t - (ph.showEnd - 0.12)) / 0.12);
        float scale = 1f, dy = 0;
        if (look.anim == Look.A_POP) scale = 0.88f + 0.12f * Util.ease(in);
        else dy = 34f * (1f - Util.ease(in));

        if (look.pill) {
            float w = 0;
            for (int i = 0; i < l.getLineCount(); i++) w = Math.max(w, l.getLineRight(i) - l.getLineLeft(i));
            float x0 = CX - w / 2f - 40, x1 = CX + w / 2f + 40;
            fill.setColor(Bg.wa(lk.light() ? 0xFFFFFFFF : 0xFF000000, (int) ((lk.light() ? 120 : 110) * Util.clamp(a))));
            rect.set(x0, top - 10 + dy, x1, top + l.getHeight() + 10 + dy);
            c.drawRoundRect(rect, 44, 44, fill);
        }
        blit(c, l, top, a, scale, dy);
    }

    private Bitmap splitBmp;
    private boolean splitTried;

    private Bitmap splitPhoto(Look.Scene lk) {
        if (!splitTried) {
            splitTried = true;
            try {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeFile(lk.photoPath, o);
                int s = 1;
                while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= 1600) s *= 2;
                o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = s;
                splitBmp = android.graphics.BitmapFactory.decodeFile(lk.photoPath, o);
            } catch (Throwable ignored) { }
        }
        return splitBmp;
    }

    /** Split layout: the quote in dark letters on a light page at the top, the picture of who said it filling the rest. */
    private void drawSplit(Canvas c, double t, Look.Scene lk) {
        final float split = H * 0.40f;
        c.drawColor(0xFFFAF8F3);
        // picture: fills the whole lower part, slow zoom, face area (upper third of the picture) kept in view
        Bitmap b = splitPhoto(lk);
        float ph = H - split;
        float zoom = 1f + 0.07f * (float) Math.min(1.0, t / Math.max(1.0, tl.total));
        float sc = Math.max(W / (float) b.getWidth(), ph / (float) b.getHeight()) * zoom;
        float dw = b.getWidth() * sc, dh = b.getHeight() * sc;
        float dx = (W - dw) / 2f;
        float dy = split - Math.max(0, dh - ph) * 0.28f;
        c.save();
        c.clipRect(0, split, W, H);
        rect.set(dx, dy, dx + dw, dy + dh);
        c.drawBitmap(b, null, rect, null);
        c.restore();
        fill.setColor(0xFF111111);
        c.drawRect(0, split - 4, W, split, fill);

        String q = pr.scenes.get(0).text;
        float avail = split - 130 - 40;
        StaticLayout l = null, who = null;
        for (float sz = 66 * look.fontScale; sz >= 30; sz -= 4) {
            l = makeLayout(q, sz, 0xFF141414, W - 150, 1.22f, true);
            who = pr.label.isEmpty() ? null : makeLayout("— " + pr.label, Math.max(30, sz * 0.78f), 0xFF141414, W - 150, 1.1f, true);
            if (l.getHeight() + 36 + (who == null ? 0 : who.getHeight()) <= avail) break;
        }
        float y = 120 + (avail - (l.getHeight() + 36 + (who == null ? 0 : who.getHeight()))) / 2f;
        double qin = (t - 0.4) / 1.6;
        blit(c, l, y, Util.ease(qin), 1f, 24f * (1f - Util.ease(qin)));
        if (who != null) {
            double nin = (t - 2.0) / 1.0;
            blit(c, who, y + l.getHeight() + 36, Util.ease(nin), 1f, 14f * (1f - Util.ease(nin)));
        }
    }

    /** Card layout: the picture fills the whole screen, the quote sits in a rounded beige card over it, the name in red. */
    private void drawCard(Canvas c, double t, Look.Scene lk) {
        Bitmap b = splitPhoto(lk);
        float zoom = 1f + 0.06f * (float) Math.min(1.0, t / Math.max(1.0, tl.total));
        float sc = Math.max(W / (float) b.getWidth(), H / (float) b.getHeight()) * zoom;
        float dw = b.getWidth() * sc, dh = b.getHeight() * sc;
        rect.set((W - dw) / 2f, -Math.max(0, dh - H) * 0.15f, (W - dw) / 2f + dw, -Math.max(0, dh - H) * 0.15f + dh);
        c.drawBitmap(b, null, rect, null);

        String q = pr.scenes.get(0).text;
        float cw = W * 0.76f, pad = 44;
        StaticLayout l = null, who = null;
        for (float sz = 62 * look.fontScale; sz >= 28; sz -= 4) {
            l = makeLayout("\u00AB" + q + "\u00BB", sz, 0xFF1A1A1A, cw - 2 * pad, 1.3f, false);
            who = pr.label.isEmpty() ? null : makeLayout("\u2014 " + pr.label, Math.max(28, sz * 0.62f), 0xFFB3262E, cw - 2 * pad, 1.1f, false);
            if (l.getHeight() + (who == null ? 0 : who.getHeight() + 14) + 2 * pad <= H * 0.40f) break;
        }
        float ch = l.getHeight() + (who == null ? 0 : who.getHeight() + 14) + 2 * pad;
        float top = H * 0.56f - ch / 2f, left = (W - cw) / 2f;
        double in = Util.ease((t - 0.5) / 1.4);
        int a = (int) (255 * Util.clamp(in));
        if (a <= 0) return;
        fill.setColor(0xFFDCD4C4);
        fill.setAlpha(Math.min(a, 0xF2));
        c.drawRoundRect(left, top, left + cw, top + ch, 22, 22, fill);
        fill.setAlpha(255);
        blit(c, l, top + pad, (float) in, 1f, 0f);
        if (who != null) blit(c, who, top + pad + l.getHeight() + 14, (float) Util.ease((t - 1.6) / 1.0), 1f, 0f);
    }

    private Paint quoteShadePaint;

    private Paint quoteShade() {
        if (quoteShadePaint == null) {
            quoteShadePaint = new Paint();
            if (pr.layout == 0) quoteShadePaint.setColor(0x73000000); else
            quoteShadePaint.setShader(new android.graphics.LinearGradient(0, 0, 0, H * 0.62f,
                    new int[]{0xB0000000, 0x88000000, 0x00000000}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        }
        return quoteShadePaint;
    }

    /** Quote layout: a big opening mark, the quote itself, then an accent bar and the name of who said it. */
    private void drawQuote(Canvas c, double t, Look.Scene lk) {
        String q = pr.scenes.get(0).text;
        StaticLayout l = pr.layout == 0 ? fit(q, 86 * look.fontScale, 40, 10, lk.text, 1.25f) : fit(q, 64 * look.fontScale, 34, 8, lk.text, 1.22f);
        StaticLayout mark = makeLayout("\u201C", (pr.layout == 0 ? 260 : 170) * look.fontScale, lk.accent, MAX_W, 1.0f, false);
        StaticLayout who = pr.label.isEmpty() ? null : fit(pr.label, (pr.layout == 0 ? 56 : 44) * look.fontScale, 32, 2, lk.accent, 1.15f);
        StaticLayout src = pr.source.isEmpty() ? null : makeLayout(pr.source, pr.layout == 0 ? 36 : 30, lk.text, MAX_W, 1.1f, false);
        float gap = pr.layout == 0 ? 40 : 28;
        float total = mark.getHeight() * 0.55f + l.getHeight() + gap + 8 + gap
                + (who == null ? 0 : who.getHeight()) + (src == null ? 0 : src.getHeight() + 10);
        float top = pr.layout == 0 ? H * 0.44f - total / 2f : H * 0.11f;   // upper part of the screen, so the photo stays visible below

        double in = (t - 0.25) / 1.1;
        blit(c, mark, top - mark.getHeight() * 0.2f, Util.ease(in), 0.8f + 0.2f * Util.ease(in), 0);
        float qTop = top + mark.getHeight() * 0.55f;
        double qin = (t - 0.6) / 1.8;
        blit(c, l, qTop, Util.ease(qin), 1f, 36f * (1f - Util.ease(qin)));

        float y = qTop + l.getHeight() + gap;
        double win = (t - 2.3) / 0.9;
        float bw = 150 * Util.ease(win);
        fill.setColor(Bg.wa(lk.accent, 230));
        rect.set(CX - bw / 2, y, CX + bw / 2, y + 8);
        c.drawRoundRect(rect, 4, 4, fill);
        y += 8 + gap;
        double nin = (t - 2.5) / 1.0;
        if (who != null) { blit(c, who, y, Util.ease(nin), 1f, 20f * (1f - Util.ease(nin))); y += who.getHeight(); }
        if (src != null) { blit(c, src, y + 10, Util.ease(nin) * 0.8f, 1f, 0); y += src.getHeight() + 10; }
        drawCover(c, t, y + 36);
    }

    private Bitmap cover;
    private boolean coverTried;

    /** A small book cover under the quote. */
    private void drawCover(Canvas c, double t, float y) {
        if (!coverTried) {
            coverTried = true;
            if (pr.coverPath != null && !pr.coverPath.isEmpty()) {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeFile(pr.coverPath, o);
                int s = 1;
                while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= 700) s *= 2;
                o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = s;
                cover = android.graphics.BitmapFactory.decodeFile(pr.coverPath, o);
            }
        }
        if (cover == null) return;
        double in = (t - 3.2) / 0.9;
        if (in <= 0) return;
        float h = Math.max(140, Math.min(560, pr.coverSize)), w = h * cover.getWidth() / cover.getHeight();
        if (w > 640) { w = 640; h = w * cover.getHeight() / cover.getWidth(); }
        int fcol = pr.coverFrame == 1 ? 0xFFFFFFFF : pr.coverFrame == 2 ? 0xFFD9B26A : pr.coverFrame == 3 ? 0xFF000000
                : pr.coverFrame == 4 ? look.scenes.get(0).accent : 0;
        float fw = fcol == 0 ? 0 : 14;
        w = Math.min(w, 640); 
        float a = Util.ease(in);
        float cxm = W * Math.max(10, Math.min(90, pr.coverX)) / 100f;
        float x0 = Math.max(fw + 10, Math.min(W - w - fw - 10, cxm - w / 2f));
        if (pr.coverY > 0) y = Math.max(fw + 10, Math.min(H - h - fw - 10, H * pr.coverY / 100f - h / 2f));
        fill.setColor(Bg.wa(0xFF000000, (int) (120 * a)));
        rect.set(x0 - fw + 8, y - fw + 10, x0 + w + fw + 8, y + h + fw + 10);
        c.drawRoundRect(rect, 10, 10, fill);
        layerPaint.setAlpha((int) (255 * a));
        int save = c.saveLayer(x0 - fw - 4, y - fw - 4, x0 + w + fw + 4, y + h + fw + 4, layerPaint);
        if (fw > 0) {
            fill.setColor(fcol);
            rect.set(x0 - fw, y - fw, x0 + w + fw, y + h + fw);
            c.drawRoundRect(rect, 12, 12, fill);
        }
        android.graphics.Path clip = new android.graphics.Path();
        rect.set(x0, y, x0 + w, y + h);
        clip.addRoundRect(rect, 10, 10, android.graphics.Path.Direction.CW);
        c.clipPath(clip);
        c.drawBitmap(cover, null, rect, null);
        c.restoreToCount(save);
    }

    private void drawHandle(Canvas c, double t, Look.Scene lk) {
        if (handle.isEmpty()) return;
        float a = Util.ease((t - 0.3) / 0.8) * 0.6f;
        StaticLayout l = makeLayout(handle, 34, lk.text, MAX_W, 1.0f, false);
        blit(c, l, pr.type.equals("quote") ? H * 0.82f : H * 0.705f, a, 1f, 0);
    }

    private String creditText;

    /** The music attribution, small and quiet under the handle, for the whole video (links stay in the description). */
    private void drawMusicCredit(Canvas c, double t, Look.Scene lk) {
        if (creditText == null) {
            String m = pr.musicCredit == null ? "" : pr.musicCredit.replaceAll("https?://\\S+", "")
                    .replaceAll("\\s*[—–-]\\s*$", "").replaceAll("\\s+", " ").trim();
            if (m.length() > 110) m = m.substring(0, 107).trim() + "…";
            creditText = m.isEmpty() ? "" : "♪ " + m;
        }
        if (creditText.isEmpty()) return;
        float a = Util.ease((t - 0.3) / 0.8) * 0.7f;
        StaticLayout l = makeLayout(creditText, 26, lk.text, MAX_W, 1.0f, true);
        float y = (pr.type.equals("quote") ? H * 0.82f : H * 0.705f) + (handle.isEmpty() ? 0 : 52);
        blit(c, l, y, a, 1f, 0);
    }
}
