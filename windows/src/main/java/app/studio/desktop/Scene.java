package app.studio.desktop;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.MultipleGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * Calm moving backgrounds drawn by the app itself (no photos, no copyright): misty snowy forest, candle, rain on glass,
 * ink on old paper, night sky, sea at sunset, desert dunes, a sunbeam with dust, falling leaves, incense smoke.
 * What never moves is drawn once; each frame only draws the small moving things, so videos stay fast.
 * Everything is laid out on a 1080-wide canvas — the same scenes, numbers and colours as the Android app.
 */
final class Scene {
    static final String[] NAMES = {"غابة وتلج", "شمعة", "مطر على الإزاز", "حبر وورق قديم", "سما بالليل",
            "البحر وقت الغروب", "كثبان الصحرا", "شعاع نور", "ورق الخريف", "دخان بخور"};
    /** Dark text (light scene) or light text (dark scene). */
    static final boolean[] LIGHT = {true, false, false, true, false, false, true, false, true, false};
    /** Where the middle of the quote sits (0 top … 1 bottom). */
    static final float[] TEXT_Y = {0.70f, 0.36f, 0.48f, 0.64f, 0.44f, 0.32f, 0.30f, 0.52f, 0.50f, 0.40f};

    final int kind;
    private final float W, H, scale;
    private final int seed;
    private final Path2D.Float path = new Path2D.Float();

    /** scale = output pixels per layout unit (for the few soft parts that are drawn as pictures). */
    Scene(int kind, float w, float h, int seed, float scale) {
        this.kind = Math.max(0, Math.min(NAMES.length - 1, kind));
        this.W = w;
        this.H = h;
        this.seed = seed;
        this.scale = scale;
    }

    boolean light() { return LIGHT[kind]; }

    float textY() { return TEXT_Y[kind]; }

    /** A steady random number in 0..1 for particle i, property k. */
    private float r(int i, int k) {
        long x = (seed * 31L + i) * 0x9E3779B97F4A7C15L + k * 0xBF58476D1CE4E5B9L;
        x ^= x >>> 31; x *= 0x94D049BB133111EBL; x ^= x >>> 29;
        return (x >>> 40) / (float) (1L << 24);
    }

    // ------------------------------------------------------------------ small drawing helpers

    private static void glow(Graphics2D c, float x, float y, float rad, int color, float alpha) {
        alpha = Math.max(0, Math.min(1, alpha));
        if (alpha <= 0 || rad <= 0) return;
        Composite old = c.getComposite();
        c.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        BufferedImage puff = Gfx.puff(color);
        AffineTransform at = new AffineTransform();
        at.translate(x - rad, y - rad);
        at.scale(2 * rad / 256.0, 2 * rad / 256.0);
        c.drawImage(puff, at, null);
        c.setComposite(old);
    }

    static LinearGradientPaint lin(float x0, float y0, float x1, float y1, int[] cols, float[] pos) {
        if (x0 == x1 && y0 == y1) y1 += 0.01f;
        Color[] cs = new Color[cols.length];
        for (int i = 0; i < cols.length; i++) cs[i] = Gfx.c(cols[i]);
        if (pos == null) {
            pos = new float[cols.length];
            for (int i = 0; i < cols.length; i++) pos[i] = cols.length == 1 ? 0 : i / (float) (cols.length - 1);
        }
        return new LinearGradientPaint(x0, y0, x1, y1, pos, cs, MultipleGradientPaint.CycleMethod.NO_CYCLE);
    }

    static LinearGradientPaint lin(float x0, float y0, float x1, float y1, int a, int b) {
        return lin(x0, y0, x1, y1, new int[]{a, b}, null);
    }

    static RadialGradientPaint rad(float cx, float cy, float r, int[] cols, float[] pos) {
        Color[] cs = new Color[cols.length];
        for (int i = 0; i < cols.length; i++) cs[i] = Gfx.c(cols[i]);
        if (pos == null) {
            pos = new float[cols.length];
            for (int i = 0; i < cols.length; i++) pos[i] = i / (float) (cols.length - 1);
        }
        return new RadialGradientPaint(cx, cy, Math.max(0.01f, r), pos, cs, MultipleGradientPaint.CycleMethod.NO_CYCLE);
    }

    static RadialGradientPaint rad(float cx, float cy, float r, int a, int b) {
        return rad(cx, cy, r, new int[]{a, b}, null);
    }

    private void rect(Graphics2D c, float l, float t, float rr, float b) { c.fill(new Rectangle2D.Float(l, t, rr - l, b - t)); }

    private void all(Graphics2D c) { rect(c, 0, 0, W, H); }

    private void color(Graphics2D c, int argb) { c.setPaint(Gfx.c(argb)); }

    private static void circle(Graphics2D c, float x, float y, float r) { c.fill(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r)); }

    private static void line(Graphics2D c, float x0, float y0, float x1, float y1, float w) {
        c.setStroke(new BasicStroke(w));
        c.draw(new Line2D.Float(x0, y0, x1, y1));
    }

    private void fill(Graphics2D c, int top, int bottom) {
        c.setPaint(lin(0, 0, 0, H, top, bottom));
        all(c);
    }

    private void fill3(Graphics2D c, int a, int b, int d, float mid) {
        c.setPaint(lin(0, 0, 0, H, new int[]{a, b, d}, new float[]{0, mid, 1}));
        all(c);
    }

    // ================================================================== what never moves

    void drawStatic(Graphics2D c) {
        switch (kind) {
            case 0: forest(c); break;
            case 1: {
                color(c, 0xFF070605);
                all(c);
                c.setPaint(rad(W / 2, H * 0.62f, H * 0.6f, new int[]{0xFF3A2614, 0xFF140D08, 0xFF050403}, new float[]{0, 0.45f, 1}));
                all(c);
                // the candle
                float cx = W / 2, top = H * 0.67f;
                c.setPaint(lin(cx - 48, 0, cx + 48, 0, new int[]{0xFFB9A88C, 0xFFF4EAD6, 0xFF9A8A70}, new float[]{0, 0.4f, 1}));
                c.fill(new RoundRectangle2D.Float(cx - 48, top, 96, H * 0.86f - top, 20, 20));
                color(c, 0xFF2A1E14);
                line(c, cx, top - 22, cx, top + 2, 4);
                // a soft table edge
                c.setPaint(lin(0, H * 0.86f, 0, H, 0xFF1E140C, 0xFF050302));
                rect(c, 0, H * 0.86f, W, H);
                break;
            }
            case 2: {
                fill(c, 0xFF0D1520, 0xFF1C2735);
                int[] cols = {0xFFFFB35C, 0xFF5CC8D6, 0xFFFF6B6B, 0xFFFFE08A, 0xFF8FA8FF};
                for (int i = 0; i < 34; i++)
                    glow(c, r(i, 1) * W, H * (0.15f + 0.8f * r(i, 2)), 50 + 120 * r(i, 3), cols[i % cols.length], 0.18f + 0.25f * r(i, 4));
                color(c, 0x55000000);
                all(c);
                // little droplets that stay on the glass
                for (int i = 0; i < 420; i++) {
                    float x = r(i, 5) * W, y = r(i, 6) * H, s = 1.5f + 4 * r(i, 7);
                    color(c, 0x33FFFFFF);
                    circle(c, x, y, s);
                    color(c, 0x55FFFFFF);
                    circle(c, x - s * 0.3f, y - s * 0.3f, s * 0.35f);
                }
                break;
            }
            case 3: paper(c); break;
            case 4: {
                fill3(c, 0xFF03050D, 0xFF0E1530, 0xFF2A2246, 0.6f);
                // the milky way: a soft band of light and many faint stars
                for (int i = 0; i < 26; i++) {
                    float u = r(i, 11);
                    glow(c, u * W, H * (0.1f + 0.45f * u) + (r(i, 12) - 0.5f) * 160, 140 + 160 * r(i, 13), 0xFFB9B4E8, 0.07f);
                }
                for (int i = 0; i < 900; i++) {
                    float u = r(i, 14);
                    float x = u * W, y = H * (0.1f + 0.45f * u) + (r(i, 15) - 0.5f) * 420;
                    color(c, Gfx.argb(Math.round(40 + 90 * r(i, 16)), 255, 255, 255));
                    circle(c, x, y, 0.8f + 1.3f * r(i, 17));
                }
                // hills
                path.reset();
                path.moveTo(0, H);
                for (int x = 0; x <= W; x += 20) path.lineTo(x, H * 0.86f - 60 * (float) Math.sin(x / 210.0 + seed) - 30 * (float) Math.sin(x / 77.0));
                path.lineTo(W, H);
                path.closePath();
                color(c, 0xFF040509);
                c.fill(path);
                break;
            }
            case 5: {
                float hz = H * 0.6f;
                c.setPaint(lin(0, 0, 0, hz, new int[]{0xFF2B1E44, 0xFF8E3F6E, 0xFFE57D5A, 0xFFF7B867}, new float[]{0, 0.45f, 0.8f, 1}));
                rect(c, 0, 0, W, hz);
                glow(c, W / 2, hz - 40, 420, 0xFFFFD49A, 0.55f);
                color(c, 0xFFFFE6B8);
                circle(c, W / 2, hz - 30, 82);
                c.setPaint(lin(0, hz, 0, H, new int[]{0xFF5A3A55, 0xFF23243D, 0xFF0C0E1C}, new float[]{0, 0.4f, 1}));
                rect(c, 0, hz, W, H);
                break;
            }
            case 6: {
                fill3(c, 0xFFF4DDB8, 0xFFEFC596, 0xFFE2A76E, 0.6f);
                glow(c, W * 0.72f, H * 0.5f, 380, 0xFFFFF1D6, 0.7f);
                int[] cols = {0xFFDDA15F, 0xFFC9864A, 0xFFAD6A35};
                for (int l = 0; l < 3; l++) {
                    float base = H * (0.62f + 0.11f * l);
                    path.reset();
                    path.moveTo(0, H);
                    for (int x = 0; x <= W; x += 12)
                        path.lineTo(x, base - (70 - 12 * l) * (float) Math.sin(x / (230.0 - 40 * l) + l * 1.7 + seed)
                                - 25 * (float) Math.sin(x / 61.0 + l));
                    path.lineTo(W, H);
                    path.closePath();
                    color(c, cols[l]);
                    c.fill(path);
                }
                break;
            }
            case 7: {
                color(c, 0xFF090807);
                all(c);
                c.setPaint(rad(W * 0.75f, 0, H * 0.9f, 0xFF2A2017, 0xFF090807));
                all(c);
                break;
            }
            case 8: {
                fill(c, 0xFFEFE4CF, 0xFFDCC5A1);
                c.setPaint(rad(W / 2, H / 2, H * 0.75f, new int[]{0x00000000, 0x00000000, 0x55704A22}, new float[]{0, 0.55f, 1}));
                all(c);
                break;
            }
            default: {
                color(c, 0xFF0A0A0C);
                all(c);
                c.setPaint(rad(W * 0.7f, H * 0.82f, H * 0.7f, 0xFF1E1A17, 0xFF0A0A0C));
                all(c);
                // the incense stick
                color(c, 0xFF5A3A24);
                line(c, W * 0.7f, H * 0.80f, W * 0.62f, H * 0.95f, 6);
                break;
            }
        }
    }

    private void forest(Graphics2D c) {
        fill(c, 0xFFC9C0B2, 0xFFD9CEBE);
        Random rnd = new Random(seed);
        // the trees are drawn on their own layer and softened a little, like a photo
        BufferedImage layer = Gfx.image(Math.round(W * scale), Math.round(H * scale));
        Graphics2D t = Gfx.g(layer);
        t.scale(scale, scale);
        // pines crowded to the upper left, darker in front
        for (int i = 0; i < 46; i++) {
            float x = -80 + rnd.nextFloat() * 760 * (1 - i / 80f);
            float top = -60 + rnd.nextFloat() * 520 + i * 9;
            float h = 520 + rnd.nextFloat() * 680;
            float w = h * (0.34f + rnd.nextFloat() * 0.1f);
            int shade = 36 + rnd.nextInt(26);
            t.setPaint(Gfx.c(Gfx.argb(235, shade - 6, shade + 6, shade + 12)));
            int layers = 9;
            for (int k = 0; k < layers; k++) {
                float ty = top + h * k / (float) layers, by = top + h * (k + 1.6f) / layers;
                float half = w * (0.18f + 0.82f * (k + 1) / layers) / 2;
                path.reset();
                path.moveTo(x, ty);
                int teeth = 6;
                for (int s = 0; s <= teeth; s++) {   // ragged lower edge of each layer of branches
                    float fx = x - half + 2 * half * s / teeth;
                    path.lineTo(fx, by - (s % 2 == 0 ? 0 : 22 + rnd.nextFloat() * 18));
                }
                path.closePath();
                t.fill(path);
            }
            // a little snow resting on the branches, only inside the tree
            t.setPaint(Gfx.c(0x4DE8ECEF));
            for (int k = 0; k < 14; k++) {
                float sy = top + h * (0.15f + 0.8f * rnd.nextFloat());
                float half = w * (0.18f + 0.82f * (sy - top) / h) / 2 * 0.7f;
                float sx = x - half + rnd.nextFloat() * half * 2;
                t.fill(new Ellipse2D.Float(sx, sy, 6 + rnd.nextFloat() * 8, 2 + rnd.nextFloat() * 2));
            }
        }
        t.dispose();
        Gfx.blur(layer, 2.5f * scale * 0.57735f + 0.5f);
        c.drawImage(layer, new AffineTransform(1 / scale, 0, 0, 1 / scale, 0, 0), null);
        // the forest melts into warm fog: to the right and below
        c.setPaint(lin(W * 0.28f, H * 0.18f, W * 0.68f, H * 0.42f, 0x00D3C9BA, 0xFFD3C9BA));
        all(c);
        c.setPaint(lin(0, H * 0.48f, 0, H * 0.7f, 0x00D6CCBC, 0xFFD6CCBC));
        all(c);
        // a little grain, like film
        for (int i = 0; i < 6000; i++) {
            color(c, r(i, 2) > 0.5f ? 0x0D000000 : 0x10FFFFFF);
            circle(c, r(i, 3) * W, r(i, 4) * H, 1.4f);
        }
    }

    private void paper(Graphics2D c) {
        color(c, 0xFFEFE6D2);
        all(c);
        Random rnd = new Random(seed);
        for (int i = 0; i < 9000; i++) {
            color(c, rnd.nextBoolean() ? 0x10503A1E : 0x12FFFFFF);
            circle(c, rnd.nextFloat() * W, rnd.nextFloat() * H, 0.8f + rnd.nextFloat() * 2.2f);
        }
        c.setPaint(rad(W / 2, H * 0.45f, H * 0.75f, new int[]{0x00000000, 0x00000000, 0x55705430}, new float[]{0f, 0.55f, 1f}));
        all(c);
    }

    // ================================================================== what moves (t in seconds)

    void drawFrame(Graphics2D c, float t) {
        switch (kind) {
            case 0: {   // drifting fog and falling snow
                for (int i = 0; i < 6; i++) {
                    float x = ((r(i, 20) * W + t * (14 + 10 * r(i, 21))) % (W + 900)) - 450;
                    glow(c, x, H * (0.35f + 0.35f * r(i, 22)), 380 + 200 * r(i, 23), 0xFFE7DED1, 0.32f);
                }
                for (int i = 0; i < 260; i++) {
                    float depth = r(i, 1);
                    float speed = 45 + 120 * depth, size = 1.4f + 3.6f * depth;
                    float y = (r(i, 2) * (H + 40) + speed * t) % (H + 40) - 20;
                    float x = r(i, 3) * W + 18 * (float) Math.sin(t * (0.6 + r(i, 4)) + i);
                    color(c, Gfx.argb(Math.round(130 + 120 * depth), 255, 255, 255));
                    circle(c, x, y, size);
                }
                break;
            }
            case 1: {   // the flame flickers, its light breathes
                float f = 0.5f + 0.22f * (float) Math.sin(t * 7.1) + 0.15f * (float) Math.sin(t * 13.3 + 1) + 0.08f * (float) Math.sin(t * 23 + 2);
                float cx = W / 2 + 3 * (float) Math.sin(t * 3.7), fy = H * 0.67f - 26;
                glow(c, cx, fy - 30, 520 + 60 * f, 0xFFFFA64D, 0.32f + 0.12f * f);
                glow(c, cx, fy - 30, 160 + 20 * f, 0xFFFFD08A, 0.55f + 0.2f * f);
                float fh = 78 + 16 * f, fw = 20 + 3 * f;
                path.reset();
                path.moveTo(cx + 2 * (float) Math.sin(t * 9), fy - fh);
                path.curveTo(cx + fw, fy - fh * 0.45f, cx + fw * 0.9f, fy, cx, fy);
                path.curveTo(cx - fw * 0.9f, fy, cx - fw, fy - fh * 0.45f, cx + 2 * (float) Math.sin(t * 9), fy - fh);
                c.setPaint(lin(0, fy - fh, 0, fy, new int[]{0xFFFFF3C2, 0xFFFFC15A, 0xFFFF8A2E}, new float[]{0, 0.6f, 1}));
                c.fill(path);
                glow(c, cx, fy - 10, 14, 0xFF9FC4FF, 0.7f);
                break;
            }
            case 2: {   // drops running down the glass
                for (int i = 0; i < 70; i++) {
                    float life = 3 + 5 * r(i, 30), start = r(i, 31) * life;
                    float u = ((t + start) % life) / life;
                    float x = r(i, 32) * W + 6 * (float) Math.sin(u * 9 + i);
                    float y = -40 + (H + 80) * (u * u * 0.6f + u * 0.4f);
                    float s = 5 + 6 * r(i, 33);
                    color(c, 0x26FFFFFF);
                    line(c, x, y - 90 - 60 * r(i, 34), x, y, s * 0.5f);
                    color(c, 0x80FFFFFF);
                    c.fill(new Ellipse2D.Float(x - s * 0.8f, y - s, s * 1.6f, s * 1.6f));
                    color(c, 0xCCFFFFFF);
                    circle(c, x - s * 0.25f, y - s * 0.35f, s * 0.25f);
                }
                break;
            }
            case 3: {   // a drop of ink spreading slowly in the paper
                float grow = 1 - (float) Math.exp(-t / 3.0);
                for (int i = 0; i < 40; i++) {
                    float a = r(i, 40) * 6.283f, d = (60 + 230 * r(i, 41)) * grow;
                    float x = W / 2 + (float) Math.cos(a) * d, y = H * 0.27f + (float) Math.sin(a) * d * 0.8f;
                    glow(c, x, y, (70 + 120 * r(i, 42)) * (0.4f + 0.6f * grow), 0xFF1E2A3C, 0.35f);
                }
                glow(c, W / 2, H * 0.27f, 150 * (0.3f + 0.7f * grow), 0xFF101826, 0.8f);
                break;
            }
            case 4: {   // stars twinkle, once a shooting star
                for (int i = 0; i < 280; i++) {
                    float x = r(i, 50) * W, y = r(i, 51) * H * 0.82f;
                    float tw = 0.55f + 0.45f * (float) Math.sin(t * (1.2 + 2.5 * r(i, 52)) + i);
                    color(c, Gfx.argb(Math.round(255 * tw * (0.4f + 0.6f * r(i, 53))), 255, 255, 255));
                    circle(c, x, y, 1 + 2.2f * r(i, 54));
                }
                float sh = (t - 2.2f) / 0.9f;
                if (sh > 0 && sh < 1) {
                    float x0 = W * 0.85f - sh * 520, y0 = H * 0.12f + sh * 260;
                    c.setPaint(lin(x0, y0, x0 + 180, y0 - 90, 0xFFFFFFFF, 0x00FFFFFF));
                    line(c, x0, y0, x0 + 180, y0 - 90, 3);
                }
                break;
            }
            case 5: {   // light glittering on the water under the sun
                float hz = H * 0.6f;
                for (int i = 0; i < 150; i++) {
                    float d = r(i, 60);
                    float y = hz + 12 + d * d * (H - hz);
                    float spread = 40 + 520 * d * d;
                    float x = W / 2 + (r(i, 61) - 0.5f) * 2 * spread + 30 * (float) Math.sin(t * 0.8 + i);
                    float a = 0.5f + 0.5f * (float) Math.sin(t * (2 + 3 * r(i, 62)) + i * 1.7);
                    color(c, Gfx.argb(Math.round(200 * a * (1 - d * 0.6f)), 255, 214, 160));
                    float len = 14 + 60 * d;
                    line(c, x - len / 2, y, x + len / 2, y, 2 + 3 * d);
                }
                break;
            }
            case 6: {   // sand blown off the dunes
                for (int i = 0; i < 180; i++) {
                    float sp = 120 + 260 * r(i, 70);
                    float x = (r(i, 71) * (W + 200) + sp * t) % (W + 200) - 100;
                    float y = H * (0.55f + 0.35f * r(i, 72)) + 20 * (float) Math.sin(t * 2 + i);
                    color(c, Gfx.argb(Math.round(90 + 110 * r(i, 73)), 252, 233, 200));
                    circle(c, x, y, 1.2f + 2 * r(i, 74));
                }
                break;
            }
            case 7: {   // a beam of light that sways a little, with dust floating in it
                float sway = 0.04f * (float) Math.sin(t * 0.35);
                float x0 = W * 0.72f, x1 = W * 0.9f, bx0 = W * (0.05f + sway), bx1 = W * (0.62f + sway);
                path.reset();
                path.moveTo(x0, 0);
                path.lineTo(x1, 0);
                path.lineTo(bx1, H);
                path.lineTo(bx0, H);
                path.closePath();
                c.setPaint(lin(W * 0.8f, 0, W * 0.35f, H, 0x55FFE2B0, 0x08FFE2B0));
                c.fill(path);
                for (int i = 0; i < 260; i++) {
                    float x = r(i, 80) * W + 30 * (float) Math.sin(t * 0.3 + i);
                    float y = (r(i, 81) * H - t * (6 + 10 * r(i, 82)) + H) % H;
                    float v = y / H;   // where the beam is at this height
                    float l = x0 + (bx0 - x0) * v, rgt = x1 + (bx1 - x1) * v;
                    boolean in = x > l && x < rgt;
                    color(c, Gfx.argb(in ? Math.round(150 + 100 * r(i, 83)) : 26, 255, 232, 190));
                    circle(c, x, y, in ? 1.5f + 2.2f * r(i, 84) : 1.2f);
                }
                break;
            }
            case 8: {   // leaves falling and turning
                int[] cols = {0xFFC4572A, 0xFFD98A2B, 0xFF8C3B1F, 0xFFB5651D, 0xFFA94A22};
                for (int i = 0; i < 24; i++) {
                    float sp = 55 + 75 * r(i, 90), size = 22 + 26 * r(i, 91);
                    float y = (r(i, 92) * (H + 200) + sp * t) % (H + 200) - 100;
                    float x = r(i, 93) * W + 70 * (float) Math.sin(t * (0.6 + 0.6 * r(i, 94)) + i);
                    double rot = Math.sin(t * (0.8 + r(i, 95)) + i) * 1.4;
                    AffineTransform saved = c.getTransform();
                    c.translate(x, y);
                    c.rotate(rot);
                    path.reset();
                    path.moveTo(0, -size);
                    path.curveTo(size * 0.7f, -size * 0.5f, size * 0.6f, size * 0.5f, 0, size);
                    path.curveTo(-size * 0.6f, size * 0.5f, -size * 0.7f, -size * 0.5f, 0, -size);
                    color(c, cols[i % cols.length]);
                    c.fill(path);
                    color(c, 0x55000000);
                    line(c, 0, -size * 0.9f, 0, size * 1.15f, 1.6f);
                    c.setTransform(saved);
                }
                break;
            }
            default: {   // smoke rising and curling from the incense
                float bx = W * 0.7f, by = H * 0.80f;
                glow(c, bx, by, 26, 0xFFFF7A2E, 0.8f + 0.2f * (float) Math.sin(t * 5));
                for (int k = 0; k < 80; k++) {
                    float h = k / 80f;
                    float y = by - h * H * 0.78f;
                    float amp = 10 + 160 * h * h;
                    float x = bx + amp * (float) Math.sin(h * 9 - t * 1.1 + seed) + 40 * h * (float) Math.sin(h * 3 + t * 0.4);
                    glow(c, x, y, 22 + 150 * h, 0xFFD8D8DE, 0.10f * (1 - h * 0.85f));
                }
                break;
            }
        }
    }
}
