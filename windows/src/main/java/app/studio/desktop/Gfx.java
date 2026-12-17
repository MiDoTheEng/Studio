package app.studio.desktop;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;

/** Drawing helpers shared by the video renderers: fonts, colours, pictures, blur. */
final class Gfx {
    private Gfx() {}

    // ================================================================== fonts

    private static final HashMap<String, Font> FONTS = new HashMap<>();

    /**
     * A font from the app, by the same names the Android app uses: "Cairo.ttf:700" = Cairo at weight 700 (Windows
     * can't set the weight of a variable font, so each weight ships as its own file), "Amiri-Bold.ttf" = as it is.
     */
    static Font font(String spec) {
        synchronized (FONTS) {
            Font f = FONTS.get(spec);
            if (f != null) return f;
            String[] p = spec.split(":");
            String file = p[0];
            String[] tries = p.length > 1
                    ? new String[]{"fonts-static/" + file.replace(".ttf", "") + "-" + p[1] + ".ttf", "fonts/" + file}
                    : new String[]{"fonts/" + file};
            for (String t : tries) {
                try (InputStream in = Res.open(t)) {
                    f = Font.createFont(Font.TRUETYPE_FONT, in);
                    break;
                } catch (Exception ignored) { }
            }
            if (f == null) f = new Font(Font.SANS_SERIF, Font.BOLD, 1);
            FONTS.put(spec, f);
            return f;
        }
    }

    static Font font(String spec, float size) { return font(spec).deriveFont(size); }

    /**
     * How wide a text really is once its letters are joined (Arabic) — Java's plain string width can be wrong for
     * Arabic, which pushes right-aligned text past its edge.
     */
    static float width(String s, Font f) {
        if (s == null || s.isEmpty()) return 0;
        return (float) new java.awt.font.TextLayout(s, f, TextBlock.FRC).getAdvance();
    }

    /** Draws one line of text with its right edge at x (y = baseline). */
    static void drawRight(Graphics2D g, String s, float x, float y) {
        if (s == null || s.isEmpty()) return;
        g.drawString(s, x - width(s, g.getFont()), y);
    }

    /** Draws one line of text centred on x (y = baseline). */
    static void drawCentre(Graphics2D g, String s, float x, float y) {
        if (s == null || s.isEmpty()) return;
        g.drawString(s, x - width(s, g.getFont()) / 2f, y);
    }

    // ================================================================== colours (Android style 0xAARRGGBB ints)

    static Color c(int argb) { return new Color(argb, true); }

    static int alpha(int color, float a) {
        int al = Math.max(0, Math.min(255, Math.round(a * 255)));
        return (al << 24) | (color & 0xFFFFFF);
    }

    /** The colour with its own alpha multiplied by a. */
    static Color fade(int color, float a) {
        int al = Math.max(0, Math.min(255, Math.round(((color >>> 24) & 0xFF) * a)));
        return new Color((al << 24) | (color & 0xFFFFFF), true);
    }

    static int argb(int a, int r, int g, int b) {
        return (clamp255(a) << 24) | (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
    }

    private static int clamp255(int v) { return Math.max(0, Math.min(255, v)); }

    // ================================================================== drawing

    static BufferedImage image(int w, int h) {
        return new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB_PRE);
    }

    static Graphics2D g(BufferedImage b) {
        Graphics2D g = b.createGraphics();
        quality(g);
        return g;
    }

    static void quality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
    }

    /** Draws a picture with an overall opacity. */
    static void draw(Graphics2D g, BufferedImage img, double x, double y, float alpha) {
        if (alpha <= 0 || img == null) return;
        java.awt.Composite old = g.getComposite();
        if (alpha < 1) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        g.drawImage(img, (int) Math.round(x), (int) Math.round(y), null);
        g.setComposite(old);
    }

    static void draw(Graphics2D g, BufferedImage img, AffineTransform at, float alpha) {
        if (alpha <= 0 || img == null) return;
        java.awt.Composite old = g.getComposite();
        if (alpha < 1) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        g.drawImage(img, at, null);
        g.setComposite(old);
    }

    // ================================================================== soft light (fog, glows, smoke)

    private static final HashMap<Integer, BufferedImage> PUFFS = new HashMap<>();

    /** A soft round light in one colour (the Android app tints one white "puff" the same way). */
    static BufferedImage puff(int rgb) {
        synchronized (PUFFS) {
            BufferedImage b = PUFFS.get(rgb & 0xFFFFFF);
            if (b != null) return b;
            b = image(256, 256);
            Graphics2D g = g(b);
            int c = rgb & 0xFFFFFF;
            g.setPaint(new RadialGradientPaint(128f, 128f, 128f, new float[]{0f, 0.45f, 1f},
                    new Color[]{c(0xFF000000 | c), c(0x88000000 | c), c(c)}));
            g.fill(new Ellipse2D.Float(0, 0, 256, 256));
            g.dispose();
            PUFFS.put(rgb & 0xFFFFFF, b);
            return b;
        }
    }

    // ================================================================== blur

    /** A soft blur (three box passes ≈ a gaussian with this sigma), in place. Works on premultiplied pictures. */
    static void blur(BufferedImage img, float sigma) {
        if (sigma < 0.5f) return;
        int r = Math.max(1, Math.round((float) (Math.sqrt(4 * sigma * sigma + 1) - 1) / 2f));
        BufferedImage b = img.getType() == BufferedImage.TYPE_INT_ARGB_PRE ? img : null;
        if (b == null) throw new IllegalArgumentException("blur needs TYPE_INT_ARGB_PRE");
        int w = b.getWidth(), h = b.getHeight();
        int[] px = ((DataBufferInt) b.getRaster().getDataBuffer()).getData();
        int[] tmp = new int[px.length];
        for (int pass = 0; pass < 3; pass++) {
            boxH(px, tmp, w, h, r);
            boxV(tmp, px, w, h, r);
        }
    }

    private static void boxH(int[] in, int[] out, int w, int h, int r) {
        int div = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = in[row + Math.max(0, Math.min(w - 1, i))];
                sa += p >>> 24; sr += (p >> 16) & 0xFF; sg += (p >> 8) & 0xFF; sb += p & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                out[row + x] = ((sa / div) << 24) | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int a = in[row + Math.min(w - 1, x + r + 1)], d = in[row + Math.max(0, x - r)];
                sa += (a >>> 24) - (d >>> 24);
                sr += ((a >> 16) & 0xFF) - ((d >> 16) & 0xFF);
                sg += ((a >> 8) & 0xFF) - ((d >> 8) & 0xFF);
                sb += (a & 0xFF) - (d & 0xFF);
            }
        }
    }

    private static void boxV(int[] in, int[] out, int w, int h, int r) {
        int div = 2 * r + 1;
        for (int x = 0; x < w; x++) {
            int sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = in[Math.max(0, Math.min(h - 1, i)) * w + x];
                sa += p >>> 24; sr += (p >> 16) & 0xFF; sg += (p >> 8) & 0xFF; sb += p & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                out[y * w + x] = ((sa / div) << 24) | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int a = in[Math.min(h - 1, y + r + 1) * w + x], d = in[Math.max(0, y - r) * w + x];
                sa += (a >>> 24) - (d >>> 24);
                sr += ((a >> 16) & 0xFF) - ((d >> 16) & 0xFF);
                sg += ((a >> 8) & 0xFF) - ((d >> 8) & 0xFF);
                sb += (a & 0xFF) - (d & 0xFF);
            }
        }
    }

    /**
     * A shadow (or glow) under whatever is drawn in `src`: its shape, in one colour, blurred and moved. Android's
     * setShadowLayer(radius, dx, dy, colour); radius and offsets in output pixels.
     */
    static BufferedImage withShadow(BufferedImage src, float radius, float dx, float dy, int color) {
        int w = src.getWidth(), h = src.getHeight();
        BufferedImage sh = image(w, h);
        int[] s = ((DataBufferInt) src.getRaster().getDataBuffer()).getData();
        int[] d = ((DataBufferInt) sh.getRaster().getDataBuffer()).getData();
        int ca = color >>> 24, cr = (color >> 16) & 0xFF, cg = (color >> 8) & 0xFF, cb = color & 0xFF;
        for (int i = 0; i < s.length; i++) {
            int a = (s[i] >>> 24) * ca / 255;
            d[i] = (a << 24) | ((cr * a / 255) << 16) | ((cg * a / 255) << 8) | (cb * a / 255);
        }
        blur(sh, radius * 0.57735f + 0.5f);
        BufferedImage out = image(w, h);
        Graphics2D g = g(out);
        g.drawImage(sh, Math.round(dx), Math.round(dy), null);
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    // ================================================================== pictures

    /** Reads a picture at most `maxSide` pixels on its long side (decoded smaller when it's huge). */
    static BufferedImage readImage(File f, int maxSide, boolean exif) throws Exception {
        BufferedImage b = null;
        try (ImageInputStream in = ImageIO.createImageInputStream(f)) {
            if (in == null) throw new Exception("الصورة دي مش بتتفتح.");
            Iterator<ImageReader> it = ImageIO.getImageReaders(in);
            if (!it.hasNext()) throw new Exception("الصورة دي مش بتتفتح.");
            ImageReader r = it.next();
            try {
                r.setInput(in, true, true);
                int w = r.getWidth(0), h = r.getHeight(0);
                int s = 1;
                while (Math.max(w, h) / (s * 2) >= maxSide) s *= 2;
                ImageReadParam p = r.getDefaultReadParam();
                if (s > 1) p.setSourceSubsampling(s, s, 0, 0);
                b = r.read(0, p);
            } finally {
                r.dispose();
            }
        }
        if (b == null) throw new Exception("الصورة دي مش بتتفتح.");
        BufferedImage out = image(b.getWidth(), b.getHeight());
        Graphics2D g = out.createGraphics();
        g.drawImage(b, 0, 0, null);
        g.dispose();
        if (exif) out = rotateByExif(f, out);
        if (Math.max(out.getWidth(), out.getHeight()) > maxSide * 1.5) {
            float k = maxSide / (float) Math.max(out.getWidth(), out.getHeight());
            out = scaled(out, Math.round(out.getWidth() * k), Math.round(out.getHeight() * k));
        }
        return out;
    }

    static BufferedImage scaled(BufferedImage b, int w, int h) {
        BufferedImage o = image(w, h);
        Graphics2D g = g(o);
        g.drawImage(b, 0, 0, w, h, null);
        g.dispose();
        return o;
    }

    private static BufferedImage rotateByExif(File f, BufferedImage b) {
        try {
            Metadata m = ImageMetadataReader.readMetadata(f);
            ExifIFD0Directory d = m.getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (d == null || !d.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) return b;
            int o = d.getInt(ExifIFD0Directory.TAG_ORIENTATION);
            int deg = o == 6 ? 90 : o == 3 ? 180 : o == 8 ? 270 : 0;
            if (deg == 0) return b;
            int w = b.getWidth(), h = b.getHeight();
            boolean swap = deg != 180;
            BufferedImage r = image(swap ? h : w, swap ? w : h);
            Graphics2D g = g(r);
            g.translate(r.getWidth() / 2.0, r.getHeight() / 2.0);
            g.rotate(Math.toRadians(deg));
            g.drawImage(b, -w / 2, -h / 2, null);
            g.dispose();
            return r;
        } catch (Exception e) {
            return b;
        }
    }

    /** Average brightness (0..255) of the middle of a picture, where the quote goes. */
    static float middleLight(BufferedImage b) {
        if (b == null) return 0;
        BufferedImage s = scaled(b, 36, 64);
        long sum = 0;
        int n = 0;
        for (int y = 20; y < 44; y++) for (int x = 4; x < 32; x++) {
            int c = s.getRGB(x, y);
            sum += (299 * ((c >> 16) & 0xFF) + 587 * ((c >> 8) & 0xFF) + 114 * (c & 0xFF)) / 1000;
            n++;
        }
        return sum / (float) n;
    }
}
