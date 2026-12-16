package app.studio.reel;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.Random;

/** One scene's animated background, drawn entirely in code (so it is original and never copyrighted). */
final class Bg {
    private static final int W = Renderer.W, H = Renderer.H;

    private final Look.Scene lk;
    private final Random rnd;
    private Bitmap base;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix m = new Matrix();
    private final RectF rect = new RectF();

    private float[][] stars, motes, blobs, nodes;
    private Bitmap blobSprite;
    private Path geoPath;
    private double[][] dunes, silk;
    private float cx, cy;
    private Bitmap photo;
    private Paint shade;
    private float panX, panY;

    Bg(Look.Scene lk) {
        this.lk = lk;
        this.rnd = new Random(lk.seed);
        stroke.setStyle(Paint.Style.STROKE);
        build();
    }

    boolean light() { return lk.light(); }

    private void buildPhoto() {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(lk.photoPath, o);
            int side = Math.max(o.outWidth, o.outHeight), s = 1;
            while (side / s > 1800) s *= 2;
            o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = s;
            photo = android.graphics.BitmapFactory.decodeFile(lk.photoPath, o);
        } catch (Throwable e) {
            photo = null;
        }
        if (photo == null) return;
        shade = new Paint();
        shade.setShader(new LinearGradient(0, 0, 0, H,
                new int[]{0xA0000000, 0x70000000, 0x90000000, 0xD0000000}, new float[]{0f, 0.35f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        panX = rnd.nextBoolean() ? 1f : -1f;
        panY = rnd.nextBoolean() ? 1f : -1f;
    }

    void dispose() {
        if (photo != null) { photo.recycle(); photo = null; }
        if (base != null) { base.recycle(); base = null; }
        if (blobSprite != null) { blobSprite.recycle(); blobSprite = null; }
    }

    private void build() {
        if (lk.style == Look.PHOTO) {
            buildPhoto();
            if (photo != null) return;
            lk.style = Look.NIGHT;   // the photo could not be read: fall back to a drawn background
            lk.pal = 0;
            lk.top = Look.PAL[Look.NIGHT][0][0];
            lk.bottom = Look.PAL[Look.NIGHT][0][1];
        }
        base = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(base);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (lk.style == Look.PARCH) {
            c.drawColor(lk.top);
            for (int i = 0; i < 46; i++) {
                float x = rnd.nextFloat() * W, y = rnd.nextFloat() * H, r = 80 + rnd.nextFloat() * 380;
                int a = 18 + rnd.nextInt(40);
                p.setShader(new RadialGradient(x, y, r, wa(lk.bottom, a), wa(lk.bottom, 0), Shader.TileMode.CLAMP));
                c.drawCircle(x, y, r, p);
            }
            p.setShader(new RadialGradient(W / 2f, H * 0.46f, H * 0.72f,
                    new int[]{0x00000000, 0x00000000, wa(darker(lk.bottom, 0.45f), 150)},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, p);
        } else {
            p.setShader(new LinearGradient(0, 0, 0, H, lk.top, lk.bottom, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, p);
        }
        p.setShader(null);

        switch (lk.style) {
            case Look.NIGHT:
                stars = new float[150][];
                for (int i = 0; i < stars.length; i++)
                    stars[i] = new float[]{rnd.nextFloat() * W, rnd.nextFloat() * H * 0.85f,
                            0.8f + rnd.nextFloat() * 2.6f, 0.3f + rnd.nextFloat() * 1.6f, rnd.nextFloat() * 6.28f};
                break;
            case Look.GEO: {
                geoPath = new Path();
                float sp = 150 + rnd.nextInt(70), R = sp * 0.46f;
                float D = (float) Math.hypot(W, H) * 0.7f;
                for (float y = -D; y <= D; y += sp)
                    for (float x = -D; x <= D; x += sp) addStar(geoPath, x, y, R);
                break;
            }
            case Look.BOKEH: {
                blobSprite = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
                Canvas bc = new Canvas(blobSprite);
                Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
                bp.setShader(new RadialGradient(128, 128, 128, new int[]{0xFFFFFFFF, 0x88FFFFFF, 0x00FFFFFF},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                bc.drawCircle(128, 128, 128, bp);
                blobs = new float[22][];
                for (int i = 0; i < blobs.length; i++)
                    blobs[i] = new float[]{rnd.nextFloat() * W, rnd.nextFloat() * H, 60 + rnd.nextFloat() * 220,
                            6 + rnd.nextFloat() * 22, 0.05f + rnd.nextFloat() * 0.2f, rnd.nextInt(3), rnd.nextFloat() * 6.28f};
                break;
            }
            case Look.DUNES:
                dunes = new double[4][];
                for (int i = 0; i < 4; i++)
                    dunes[i] = new double[]{0.66 + i * 0.075 + rnd.nextDouble() * 0.02, 25 + rnd.nextDouble() * 50,
                            0.002 + rnd.nextDouble() * 0.003, rnd.nextDouble() * 6.28, 0.004 + rnd.nextDouble() * 0.004,
                            rnd.nextDouble() * 6.28, 4 + rnd.nextDouble() * 10};
                break;
            case Look.SILK:
                silk = new double[3][];
                for (int i = 0; i < 3; i++)
                    silk[i] = new double[]{0.25 + rnd.nextDouble() * 0.5, 60 + rnd.nextDouble() * 140, 0.002 + rnd.nextDouble() * 0.003,
                            rnd.nextDouble() * 6.28, 0.2 + rnd.nextDouble() * 0.4, 80 + rnd.nextDouble() * 160};
                break;
            case Look.RINGS:
                cx = W * (0.35f + rnd.nextFloat() * 0.3f);
                cy = H * (0.30f + rnd.nextFloat() * 0.2f);
                break;
            case Look.GRID:
                nodes = new float[16][];
                for (int i = 0; i < nodes.length; i++)
                    nodes[i] = new float[]{rnd.nextInt(W / 90 + 1), rnd.nextInt(H / 90 + 1), rnd.nextFloat() * 6.28f, 0.8f + rnd.nextFloat() * 1.6f};
                break;
            default:
        }

        if (lk.particles > 0) {
            int n = lk.particles == 1 ? 50 : 34;
            motes = new float[n][];
            for (int i = 0; i < n; i++)
                motes[i] = new float[]{rnd.nextFloat() * W, rnd.nextFloat() * H, 1.4f + rnd.nextFloat() * 3.2f,
                        (lk.particles == 1 ? 8 : 26) + rnd.nextFloat() * 20, rnd.nextFloat() * 6.28f, 0.15f + rnd.nextFloat() * 0.45f};
        }
    }

    /** @param t video time; @param u 0..1 progress through this scene's slot */
    void draw(Canvas c, double t, double u) {
        if (photo != null) {
            float pw = photo.getWidth(), ph = photo.getHeight();
            float sc = Math.max(W / pw, H / ph) * (1.07f + 0.12f * (float) u);
            float dw = pw * sc, dh = ph * sc;
            float tx = (W - dw) / 2f + (dw - W) * 0.30f * ((float) u - 0.5f) * panX;
            float ty = (H - dh) / 2f + (dh - H) * 0.30f * ((float) u - 0.5f) * panY;
            m.setScale(sc, sc);
            m.postTranslate(tx, ty);
            c.drawBitmap(photo, m, bmpPaint);
            c.drawRect(0, 0, W, H, shade);
            return;
        }
        switch (lk.style) {
            case Look.PARCH: {
                float s = 1f + 0.06f * (float) u;
                m.setScale(s, s, W / 2f, H / 2f);
                c.drawBitmap(base, m, bmpPaint);
                break;
            }
            case Look.NIGHT: {
                c.drawBitmap(base, 0, 0, null);
                float mx = W * 0.76f - (float) t * 3f, my = H * 0.14f + (float) t * 1.2f;
                fill.setShader(new RadialGradient(mx, my, 230, wa(lk.accent, 110), wa(lk.accent, 0), Shader.TileMode.CLAMP));
                c.drawCircle(mx, my, 230, fill);
                fill.setShader(null);
                fill.setColor(wa(lk.text, 235));
                c.drawCircle(mx, my, 44, fill);
                fill.setColor(wa(lk.top, 255));
                c.drawCircle(mx + 18, my - 10, 40, fill);   // crescent
                for (float[] s : stars) {
                    float tw = 0.5f + 0.5f * (float) Math.sin(t * s[3] * 2 + s[4]);
                    fill.setColor(wa(lk.text, (int) (60 + 180 * tw)));
                    c.drawCircle(s[0], s[1], s[2], fill);
                }
                break;
            }
            case Look.GEO: {
                c.drawBitmap(base, 0, 0, null);
                c.save();
                c.translate(W / 2f, H * 0.46f);
                c.rotate((float) (t * 1.6));
                float sc = 1f + 0.04f * (float) Math.sin(t * 0.25);
                c.scale(sc, sc);
                stroke.setStrokeWidth(2.2f);
                stroke.setColor(wa(lk.accent, 46));
                c.drawPath(geoPath, stroke);
                c.restore();
                break;
            }
            case Look.BOKEH: {
                c.drawBitmap(base, 0, 0, null);
                for (float[] b : blobs) {
                    float rad = b[2];
                    float y = (float) (((b[1] - t * b[3]) % (H + 2 * rad) + (H + 2 * rad)) % (H + 2 * rad)) - rad;
                    float x = b[0] + 30f * (float) Math.sin(t * 0.3 + b[6]);
                    int col = b[5] == 0 ? lk.accent : b[5] == 1 ? lk.text : blend(lk.accent, lk.bottom, 0.5f);
                    float a = b[4] * (0.7f + 0.3f * (float) Math.sin(t * 0.8 + b[6]));
                    bmpPaint.setColorFilter(new PorterDuffColorFilter(col, PorterDuff.Mode.SRC_IN));
                    bmpPaint.setAlpha((int) (255 * a));
                    rect.set(x - rad, y - rad, x + rad, y + rad);
                    c.drawBitmap(blobSprite, null, rect, bmpPaint);
                }
                bmpPaint.setColorFilter(null);
                bmpPaint.setAlpha(255);
                break;
            }
            case Look.DUNES: {
                c.drawBitmap(base, 0, 0, null);
                float sx = W * 0.62f, sy = H * 0.64f - (float) t * 1.5f;
                fill.setShader(new RadialGradient(sx, sy, W * 0.42f, wa(lk.accent, 170), wa(lk.accent, 0), Shader.TileMode.CLAMP));
                c.drawCircle(sx, sy, W * 0.42f, fill);
                fill.setShader(null);
                fill.setColor(wa(lk.accent, 235));
                c.drawCircle(sx, sy, 62, fill);
                for (int i = 0; i < dunes.length; i++) {
                    double[] d = dunes[i];
                    Path p = new Path();
                    p.moveTo(0, H);
                    for (int x = 0; x <= W; x += 24) {
                        double y = H * d[0] + d[1] * Math.sin(x * d[2] + d[3] + t * 0.02 * d[6])
                                + d[1] * 0.45 * Math.sin(x * d[4] + d[5] - t * 0.015 * d[6]);
                        p.lineTo(x, (float) y);
                    }
                    p.lineTo(W, H);
                    p.close();
                    float k = 0.72f - i * 0.16f;   // nearer dunes are darker
                    fill.setColor(darker(blend(lk.bottom, lk.top, 0.35f), k));
                    c.drawPath(p, fill);
                }
                break;
            }
            case Look.SILK: {
                c.drawBitmap(base, 0, 0, null);
                for (double[] s : silk) {
                    Path p = new Path();
                    float y0 = (float) (H * s[0]);
                    p.moveTo(0, y0);
                    for (int x = 0; x <= W; x += 24)
                        p.lineTo(x, (float) (y0 + s[1] * Math.sin(x * s[2] + s[3] + t * s[4])));
                    for (int x = W; x >= 0; x -= 24)
                        p.lineTo(x, (float) (y0 + s[5] + s[1] * 0.8 * Math.sin(x * s[2] * 1.3 + s[3] + 1 + t * s[4] * 0.8)));
                    p.close();
                    fill.setShader(new LinearGradient(0, y0 - (float) s[1], 0, y0 + (float) (s[5] + s[1]),
                            wa(lk.accent, 70), wa(lk.accent, 0), Shader.TileMode.CLAMP));
                    c.drawPath(p, fill);
                }
                fill.setShader(null);
                break;
            }
            case Look.RINGS: {
                c.drawBitmap(base, 0, 0, null);
                fill.setShader(new RadialGradient(cx, cy, 460, wa(lk.accent, 90), wa(lk.accent, 0), Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, 460, fill);
                fill.setShader(null);
                float maxR = H * 0.7f;
                int n = 7;
                for (int k = 0; k < n; k++) {
                    float rr = (float) ((t * 70 + k * (maxR / n)) % maxR);
                    float f = 1f - rr / maxR;
                    stroke.setStrokeWidth(2f + 4f * f);
                    stroke.setColor(wa(lk.accent, (int) (150 * f * f)));
                    c.drawCircle(cx, cy, rr, stroke);
                }
                stroke.setStrokeWidth(5f);
                for (int k = 0; k < 3; k++) {
                    float rr = 250 + k * 150;
                    stroke.setColor(wa(lk.accent, 120 - k * 25));
                    rect.set(cx - rr, cy - rr, cx + rr, cy + rr);
                    float start = (float) (t * (22 + k * 9) * (k % 2 == 0 ? 1 : -1)) + k * 70;
                    c.drawArc(rect, start, 62, false, stroke);
                }
                fill.setColor(wa(lk.accent, 230));
                c.drawCircle(cx, cy, 14, fill);
                break;
            }
            case Look.GRID: {
                c.drawBitmap(base, 0, 0, null);
                float sp = 90;
                float ox = (float) ((t * 14) % sp), oy = (float) ((t * 22) % sp);
                stroke.setStrokeWidth(1.6f);
                stroke.setColor(wa(lk.accent, 34));
                for (float x = -sp + ox; x < W + sp; x += sp) c.drawLine(x, 0, x, H, stroke);
                for (float y = -sp + oy; y < H + sp; y += sp) c.drawLine(0, y, W, y, stroke);
                float by = (float) ((t * 150) % (H + 400)) - 400;
                fill.setShader(new LinearGradient(0, by, 0, by + 400, wa(lk.accent, 0), wa(lk.accent, 55), Shader.TileMode.CLAMP));
                c.drawRect(0, by, W, by + 400, fill);
                fill.setShader(null);
                for (float[] nd : nodes) {
                    float a = 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.sin(t * nd[3] + nd[2]));
                    fill.setColor(wa(lk.accent, (int) (230 * a)));
                    float x = -sp + ox + (nd[0] + 1) * sp, y = -sp + oy + (nd[1] + 1) * sp;
                    c.drawRect(x - 7, y - 7, x + 7, y + 7, fill);
                }
                break;
            }
            default:
                c.drawBitmap(base, 0, 0, null);
        }
        drawMotes(c, t);
    }

    private void drawMotes(Canvas c, double t) {
        if (motes == null) return;
        int col = lk.particles == 2 ? lk.accent : lk.text;
        for (float[] p : motes) {
            float y = (float) (((p[1] - t * p[3]) % H + H) % H);
            float x = p[0] + 18f * (float) Math.sin(t * 0.5 + p[4]);
            float fl = lk.particles == 2 ? (0.6f + 0.4f * (float) Math.sin(t * 5 + p[4])) : 1f;
            fill.setColor(wa(col, (int) (255 * p[5] * fl)));
            c.drawCircle(x, y, p[2], fill);
        }
    }

    private static void addStar(Path p, float x, float y, float R) {
        for (int sq = 0; sq < 2; sq++) {
            double off = sq * Math.PI / 4;
            for (int k = 0; k < 4; k++) {
                double a = off + k * Math.PI / 2;
                float px = x + (float) (R * Math.cos(a)), py = y + (float) (R * Math.sin(a));
                if (k == 0) p.moveTo(px, py); else p.lineTo(px, py);
            }
            p.close();
        }
        p.addCircle(x, y, R * 0.32f, Path.Direction.CW);
    }

    static int wa(int c, int a) { return (Math.max(0, Math.min(255, a)) << 24) | (c & 0xFFFFFF); }

    static int darker(int c, float k) {
        return android.graphics.Color.rgb((int) (android.graphics.Color.red(c) * k),
                (int) (android.graphics.Color.green(c) * k), (int) (android.graphics.Color.blue(c) * k));
    }

    static int blend(int a, int b, float k) {
        return android.graphics.Color.rgb(
                (int) (android.graphics.Color.red(a) + (android.graphics.Color.red(b) - android.graphics.Color.red(a)) * k),
                (int) (android.graphics.Color.green(a) + (android.graphics.Color.green(b) - android.graphics.Color.green(a)) * k),
                (int) (android.graphics.Color.blue(a) + (android.graphics.Color.blue(b) - android.graphics.Color.blue(a)) * k));
    }
}
