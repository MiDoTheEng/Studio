package app.studio.desktop;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Draws one quote video frame — the same looks, sizes, colours and timing as the Android app. Everything is laid out
 * on a 1080-wide canvas and scaled to the output size. What never changes (paper, panels, the finished text) is drawn
 * once and reused, and every piece of text is drawn once into its own small picture, so each frame is just the moving
 * photo plus a few ready pictures: that is what makes rendering fast.
 */
final class QuoteRenderer {
    /** Everything the person can choose on the design screen. */
    static final class Look {
        int style = 0;            // 0 card, 1 photo + text, 2 cinematic, 3 classic paper, 4 dark, 5 moving scene
        int scene = 0;            // which moving scene (style 5), see Scene.NAMES
        File clip;                // a real filmed background (style 5); null = the drawn scene
        int font = -1;            // -1 = the style's own font
        int card = 0;             // card colour (style 0)
        int motion = 0;           // 0 slow zoom in, 1 slow zoom out, 2 still
        int reveal = 0;           // 0 line by line, 1 all together, 2 shown from the first frame
        int seconds = 0;          // 0 = by the quote's length
        float textScale = 1f, dark = 0.25f;
        boolean bw = false, showSource = false;
        String text = "", person = "", source = "", lang = "ar", handle = "";
        BufferedImage photo;      // null = no photo
        float fx = 0.5f, fy = 0.4f;

        boolean ar() { return lang.equals("ar"); }

        int durationSec() {
            if (seconds > 0) return seconds;
            int words = text.trim().isEmpty() ? 0 : text.trim().split("\\s+").length;
            return Math.max(7, Math.min(16, Math.round(4.5f + words * 0.3f)));
        }

        Look copy() {
            Look s = new Look();
            s.style = style; s.font = font; s.card = card; s.motion = motion; s.reveal = reveal;
            s.seconds = seconds; s.textScale = textScale; s.dark = dark; s.bw = bw; s.showSource = showSource;
            s.text = text; s.person = person; s.source = source; s.lang = lang; s.handle = handle;
            s.photo = photo; s.fx = fx; s.fy = fy; s.scene = scene; s.clip = clip;
            return s;
        }
    }

    static final String[] STYLE_NAMES = {"بطاقة", "صورة ونص", "سينمائي", "كلاسيك", "أسود", "مشاهد متحركة"};
    static final String[] FONT_AR = {"نسخ", "أميري", "مرقزي", "المسيري", "المراعي", "تجوّل", "القاهرة", "رقعة", "نسخ خفيف"};
    static final String[] FONT_AR_SPEC = {"NotoNaskhArabic.ttf:700", "Amiri-Bold.ttf", "MarkaziText.ttf:700", "ElMessiri.ttf:600",
            "Almarai-Bold.ttf", "Tajawal-Bold.ttf", "Cairo.ttf:700", "ArefRuqaa-Bold.ttf", "NotoNaskhArabic.ttf:500"};
    static final String[] FONT_EN = {"Baskerville", "Playfair", "DM Serif", "Lora", "Oswald", "Cairo", "Baskerville خفيف"};
    static final String[] FONT_EN_SPEC = {"LibreBaskerville.ttf:700", "PlayfairDisplay.ttf:700", "DMSerifDisplay-Regular.ttf",
            "Lora.ttf:600", "Oswald.ttf:500", "Cairo.ttf:700", "LibreBaskerville.ttf:400"};
    /** The style's own font: {arabic, english}. */
    static final int[][] STYLE_FONT = {{0, 3}, {1, 0}, {3, 1}, {1, 1}, {4, 2}, {8, 6}};
    static final String[] CARD_NAMES = {"بيج", "أبيض", "أسود", "زجاج"};
    static final int[] CARD_BG = {0xFFEBE1C9, 0xFFF7F5F0, 0xE6121214, 0xD9FFFFFF};
    static final int[] CARD_TXT = {0xFF1E1B16, 0xFF141414, 0xFFF4F0E8, 0xFF141414};
    static final int[] CARD_NAME = {0xFFA3241C, 0xFFA3241C, 0xFFE8B86D, 0xFF8A1F18};

    static final int GOLD = 0xFFE8B86D;
    static final float LW = 1080f;
    static final int FPS = 30;

    /** A piece drawn once: a picture and where its top-left goes (output pixels) when it's in its final place. */
    private static final class Sprite {
        BufferedImage img;
        float x, y;
    }

    private final Look k;
    final int W, H;
    private final float S, LH;           // output pixels per layout unit, layout height

    // layers
    private BufferedImage base, top;     // below the photo / above it (final state)
    private BufferedImage pic;           // the photo, cropped to its box (a little larger, for the zoom)
    private Rectangle2D.Float box;       // photo box (layout units)
    private boolean oval;                // the photo box is an oval / circle
    private BufferedImage ovalMask, ovalTmp;
    private float pivX, pivY;            // zoom centre inside the box (layout units)

    // text
    private final List<Sprite> lines = new ArrayList<>();
    private final List<Float> lineTop = new ArrayList<>();   // layout y of the top of each line
    private float textX, nameY, nameX, sourceY;
    private TextBlock nameL, sourceL, markL;
    private Sprite nameS, sourceS, markS, cardS, handleS;
    private float markX, markY;
    private Rectangle2D.Float card;
    private Scene scene;                 // style 5, drawn
    private Ffmpeg.Frames video;         // style 5, real footage
    private File clip;
    private boolean sceneLight;          // light background → dark text
    private float sceneTextY = 0.5f;
    private int textColor;
    private float animEnd;

    QuoteRenderer(Look k, int w, int h) {
        this.k = k;
        this.W = w;
        this.H = h;
        this.S = w / LW;
        this.LH = h / S;
        if (k.style == 5) {
            if (k.clip != null && k.clip.exists()) {
                clip = k.clip;
                BufferedImage still = Ffmpeg.still(clip, Math.min(3f, k.durationSec() / 2f), 180, 320);
                if (still != null) {
                    video = new Ffmpeg.Frames(clip, W, H, FPS);
                    sceneLight = Gfx.middleLight(still) > 150;
                    sceneTextY = 0.5f;
                }
            }
            if (video == null) {
                scene = new Scene(k.scene, LW, LH, Math.abs((k.text + k.person).hashCode()), S);
                sceneLight = scene.light();
                sceneTextY = scene.textY();
            }
        }
        layout();
        preparePhoto();
        base = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D b = Gfx.g(base);
        b.scale(S, S);
        drawBase(b);
        b.dispose();
        top = Gfx.image(W, H);
        Graphics2D t = Gfx.g(top);
        drawTop(t, 1e9f);
        t.dispose();
    }

    void release() {
        if (video != null) video.close();
    }

    float duration() { return k.durationSec(); }

    /** The whole frame at time t (seconds), onto a picture of this renderer's size. */
    void draw(Graphics2D g, float t) {
        Gfx.quality(g);
        boolean covered = pic != null && !oval && box.x <= 0 && box.y <= 0 && box.x + box.width >= LW && box.y + box.height >= LH;
        if (!covered) g.drawImage(base, 0, 0, null);
        drawPhoto(g, t);
        if (video != null) {   // real footage, filling the whole frame
            BufferedImage f = video.at(Math.min(t, duration()));
            if (f != null) g.drawImage(f, 0, 0, null);
        } else if (scene != null) {   // the moving part of the scene (snow, flame, rain…)
            Graphics2D L = (Graphics2D) g.create();
            L.scale(S, S);
            scene.drawFrame(L, t);
            L.dispose();
        }
        if (t >= animEnd || k.reveal == 2) g.drawImage(top, 0, 0, null);
        else drawTop(g, t);
    }

    // ================================================================== fonts

    private Font quoteFont(float size) {
        int i = k.font >= 0 ? k.font : STYLE_FONT[k.style][k.ar() ? 0 : 1];
        String[] specs = k.ar() ? FONT_AR_SPEC : FONT_EN_SPEC;
        return Gfx.font(specs[Math.min(i, specs.length - 1)], size);
    }

    private String nameSpec() {
        return k.ar() ? "Cairo.ttf:700" : (k.style == 1 ? "LibreBaskerville.ttf:700" : "Lora.ttf:700");
    }

    // ================================================================== layout

    /** Biggest size from `start` down to `min` whose layout fits in maxH. */
    private TextBlock fit(float start, float min, float width, float maxH, TextBlock.Align al, float spacing) {
        float sz = start * k.textScale;
        while (true) {
            TextBlock l = new TextBlock(k.text, quoteFont(sz), width, al, k.ar(), spacing);
            if (l.height <= maxH || sz <= min) return l;
            sz -= 2;
        }
    }

    private void layout() {
        boolean ar = k.ar();
        float spacing = ar ? 1.32f : 1.18f;
        TextBlock.Align start = TextBlock.Align.START, center = TextBlock.Align.CENTER, end = TextBlock.Align.END;
        TextBlock main;
        float textTop;
        float bottomSafe = LH - 400;     // Shorts puts its buttons and caption over the bottom of the screen

        String name = k.person.trim();
        String src = k.showSource ? k.source.trim() : "";
        int nameColor;
        String nameSpec = nameSpec();
        float nameTracking = 0;

        switch (k.style) {
            case 1: {   // photo on top, light panel with big text (the Hemingway look)
                float photoH = Math.round(LH * 0.49f);
                box = new Rectangle2D.Float(0, 0, LW, photoH);
                int tw = 960;
                textX = 60;
                textColor = 0xFF111111;
                main = fit(ar ? 82 : 86, 44, tw, (bottomSafe - photoH) - 260, start, spacing);
                markL = new TextBlock(ar ? "\u201D" : "\u201C", Gfx.font("LibreBaskerville.ttf:700", 150), 200, TextBlock.Align.START, false, 1f);
                markX = ar ? LW - 60 - markL.lineWidth(0) : 50;
                markY = photoH + 30;
                textTop = photoH + 150;
                nameColor = 0xFF111111;
                nameL = new TextBlock((ar ? "— " : "– ") + name, Gfx.font(nameSpec, ar ? 46 : 44), tw, end, ar, 1f);
                break;
            }
            case 2: {   // cinematic: full photo, centred white text
                box = new Rectangle2D.Float(0, 0, LW, LH);
                int tw = 900;
                textX = 90;
                textColor = 0xFFFFFFFF;
                main = fit(ar ? 76 : 78, 42, tw, 760, center, spacing);
                float block = main.height + 150;
                textTop = Math.max(320, (LH * 0.5f) - block / 2f - 40);
                nameColor = GOLD;
                nameTracking = ar ? 0 : 0.18f;
                nameL = new TextBlock(ar ? name : name.toUpperCase(), Gfx.font(nameSpec, ar ? 40 : 34), tw, center, ar, 1f, nameTracking);
                break;
            }
            case 3: {   // classic paper with an oval portrait
                textColor = 0xFF3A2A18;
                int tw = 900;
                textX = 90;
                boolean hasPic = k.photo != null;
                float ovalTop = 250, ovalH = hasPic ? 620 : 0;
                if (hasPic) {
                    box = new Rectangle2D.Float(LW / 2 - 250, ovalTop, 500, ovalH);
                    oval = true;
                }
                float avail = bottomSafe - (hasPic ? ovalTop + ovalH + 70 : 380) - 150;
                main = fit(ar ? 66 : 64, 38, tw, avail, center, spacing);
                textTop = hasPic ? ovalTop + ovalH + 80 : Math.max(380, LH * 0.45f - main.height / 2f);
                nameColor = 0xFF7A2E1E;
                nameL = new TextBlock("—  " + name + "  —", Gfx.font(nameSpec, ar ? 42 : 38), tw, center, ar, 1f);
                break;
            }
            case 4: {   // dark: round portrait, white text
                textColor = 0xFFF4F1EA;
                int tw = 900;
                textX = 90;
                boolean hasPic = k.photo != null;
                if (hasPic) {
                    box = new Rectangle2D.Float(LW / 2 - 210, 300, 420, 420);
                    oval = true;
                }
                float avail = bottomSafe - (hasPic ? 800 : 380) - 150;
                main = fit(ar ? 68 : 66, 38, tw, avail, center, spacing);
                textTop = hasPic ? 810 : Math.max(380, LH * 0.47f - main.height / 2f);
                nameColor = GOLD;
                nameTracking = ar ? 0 : 0.15f;
                nameL = new TextBlock(ar ? name : name.toUpperCase(), Gfx.font(nameSpec, ar ? 40 : 34), tw, center, ar, 1f, nameTracking);
                break;
            }
            case 5: {   // a moving scene, the quote calm and centred, a small ornament above it
                boolean lightScene = sceneLight;
                textColor = lightScene ? 0xFF2B2622 : 0xFFF2EBDD;
                int tw = 860;
                textX = 110;
                main = fit(ar ? 62 : 58, 36, tw, 620, center, spacing);
                float mid = LH * sceneTextY;
                textTop = Math.max(300, Math.min(bottomSafe - main.height - 140, mid - main.height / 2f));
                nameColor = lightScene ? 0xFF3A332D : 0xFFE6DCCB;
                String ns = ar ? "NotoNaskhArabic.ttf:500" : "LibreBaskerville.ttf:400";
                nameL = new TextBlock((ar ? "— " : "-") + name, Gfx.font(ns, 40), tw, center, ar, 1f);
                break;
            }
            default: {  // card over a full photo (the most common look)
                box = new Rectangle2D.Float(0, 0, LW, LH);
                int cw = 940, pad = 56;
                int tw = cw - pad * 2;
                textColor = CARD_TXT[k.card];
                main = fit(ar ? 64 : 58, 38, tw, 640, start, spacing);
                nameColor = CARD_NAME[k.card];
                nameL = new TextBlock(name, Gfx.font(nameSpec, ar ? 38 : 34), tw, end, ar, 1f);
                float srcH = src.isEmpty() ? 0 : 44;
                float ch = 52 + main.height + 34 + nameL.height + srcH + 40;
                float bottom = bottomSafe - 40;
                card = new Rectangle2D.Float((LW - cw) / 2f, bottom - ch, cw, ch);
                textX = card.x + pad;
                textTop = card.y + 52;
                break;
            }
        }

        // every line of the quote drawn once, so each can come in on its own
        lines.clear();
        lineTop.clear();
        float shR = 0, shDy = 0;
        int shC = 0;
        if (k.style == 2 || (k.style == 5 && !sceneLight)) { shR = 18; shDy = 4; shC = Gfx.alpha(0xFF000000, 0.7f); }
        else if (k.style == 5) { shR = 14; shC = Gfx.alpha(0xFFFFFFFF, 0.55f); }   // a soft halo on light scenes
        for (int i = 0; i < main.lineCount(); i++) {
            if (main.lineText(i).isEmpty()) continue;
            lines.add(lineSprite(main, i, textX, textTop, textColor, shR, 0, shDy, shC));
            TextLayout tl = main.lines.get(i);
            lineTop.add(textTop + main.baselines.get(i) - tl.getAscent());
        }
        float textBottom = textTop + main.height;
        nameX = textX;
        if (k.style == 2 || k.style == 4) nameY = textBottom + 90;
        else if (k.style == 5) nameY = textBottom + 40;
        else if (k.style == 3) nameY = textBottom + 50;
        else nameY = textBottom + (k.style == 1 ? 40 : 34);
        if (!name.isEmpty()) nameS = blockSprite(nameL, nameX, nameY, nameColor, 0, 0, 0, 0);
        if (!src.isEmpty()) {
            int sc = k.style == 0 ? Gfx.alpha(CARD_TXT[k.card], 0.6f) : k.style == 1 || k.style == 3 ? 0x99111111 : 0xB3FFFFFF;
            sourceL = new TextBlock(src, Gfx.font(ar ? "Cairo.ttf:500" : "Lora.ttf:400", 30), nameL.width, nameL.align, ar, 1f);
            sourceY = nameY + nameL.height + 10;
            sourceS = blockSprite(sourceL, nameX, sourceY, sc, 0, 0, 0, 0);
        }
        if (markL != null) markS = blockSprite(markL, markX, markY, 0xFF111111, 0, 0, 0, 0);
        if (card != null) cardS = cardSprite();
        String hd = k.handle.trim();
        if (!hd.isEmpty()) handleS = handleSprite(hd.toUpperCase());

        float per = lines.size() <= 1 ? 0 : Math.min(0.45f, 2.0f / lines.size());
        animEnd = 0.55f + per * Math.max(0, lines.size() - 1) + 0.7f + 0.2f + 0.6f;
    }

    // ------------------------------------------------------------------ sprites

    /** Draws something (in layout units) inside a layout rectangle into a picture, with an optional shadow. */
    private interface Painter { void paint(Graphics2D g); }

    private Sprite sprite(float lx, float ly, float lw, float lh, float shR, float shDx, float shDy, int shC, Painter p) {
        float pad = shR * 1.6f + Math.max(Math.abs(shDx), Math.abs(shDy)) + 6;
        Sprite s = new Sprite();
        int px0 = (int) Math.floor((lx - pad) * S), py0 = (int) Math.floor((ly - pad) * S);
        int px1 = (int) Math.ceil((lx + lw + pad) * S), py1 = (int) Math.ceil((ly + lh + pad) * S);
        BufferedImage img = Gfx.image(px1 - px0, py1 - py0);
        Graphics2D g = Gfx.g(img);
        g.translate(-px0, -py0);
        g.scale(S, S);
        p.paint(g);
        g.dispose();
        if (shR > 0 && (shC >>> 24) > 0) img = Gfx.withShadow(img, shR * S, shDx * S, shDy * S, shC);
        s.img = img;
        s.x = px0;
        s.y = py0;
        return s;
    }

    private Sprite lineSprite(TextBlock b, int i, float x, float y, int color, float shR, float shDx, float shDy, int shC) {
        TextLayout tl = b.lines.get(i);
        Rectangle2D r = tl.getBounds();
        float bx = x + b.xs.get(i), by = y + b.baselines.get(i);
        float l = (float) (bx + r.getX()) - 4, t = (float) (by + r.getY()) - 6;
        return sprite(l, t, (float) r.getWidth() + 8, (float) r.getHeight() + 12, shR, shDx, shDy, shC, g -> {
            g.setColor(Gfx.c(color));
            b.drawLine(g, i, x, y);
        });
    }

    private Sprite blockSprite(TextBlock b, float x, float y, int color, float shR, float shDx, float shDy, int shC) {
        float l = x, t = y - b.font.getSize2D() * 0.4f, w = b.width, h = b.height + b.font.getSize2D() * 0.8f;
        if (b.lineCount() > 0) {   // the real ink, which can reach outside the line box (marks, long letters)
            for (int i = 0; i < b.lineCount(); i++) {
                if (b.lines.get(i) == null) continue;
                Rectangle2D r = b.lines.get(i).getBounds();
                float bx = x + b.xs.get(i), by = y + b.baselines.get(i);
                l = Math.min(l, (float) (bx + r.getX()) - 4);
                t = Math.min(t, (float) (by + r.getY()) - 6);
                w = Math.max(w, (float) (bx + r.getX() + r.getWidth()) + 4 - l);
                h = Math.max(h, (float) (by + r.getY() + r.getHeight()) + 6 - t);
            }
        }
        return sprite(l, t, w, h, shR, shDx, shDy, shC, g -> {
            g.setColor(Gfx.c(color));
            b.draw(g, x, y);
        });
    }

    private Sprite cardSprite() {
        Rectangle2D.Float r = card;
        return sprite(r.x, r.y, r.width, r.height, 36, 0, 14, Gfx.alpha(0xFF000000, 0.45f), g -> {
            RoundRectangle2D rr = new RoundRectangle2D.Float(r.x, r.y, r.width, r.height, 44, 44);
            g.setColor(Gfx.c(CARD_BG[k.card]));
            g.fill(rr);
            if (k.card == 3) {   // glass: a thin light edge
                g.setStroke(new BasicStroke(2));
                g.setColor(Gfx.c(Gfx.alpha(0xFFFFFFFF, 0.9f)));
                g.draw(rr);
            }
        });
    }

    /** The channel name, small and quiet. */
    private Sprite handleSprite(String hd) {
        boolean light = k.style == 3;
        TextBlock b = new TextBlock(hd, Gfx.font("Cairo.ttf:800", 30), 2000, TextBlock.Align.START, false, 1f, 0.12f);
        float w = b.lineWidth(0);
        float baseY = k.style == 1 ? 120 : 170;
        float x = k.style == 1 ? LW - 50 - w : (LW - w) / 2;
        float y = baseY - b.baselines.get(0);
        return blockSprite(b, x, y, light ? 0x99412E1A : 0xD9FFFFFF, light ? 0 : 8, 0, 2, 0x99000000);
    }

    private void blit(Graphics2D g, Sprite s, float dy, float alpha) {
        if (s == null || alpha <= 0) return;
        Gfx.draw(g, s.img, s.x, s.y + dy * S, Math.min(1, alpha));
    }

    // ================================================================== photo

    private void preparePhoto() {
        if (k.photo == null || box == null) return;
        BufferedImage src = k.photo;
        float bw = box.width, bh = box.height;
        float aspect = bw / bh;
        int sw = src.getWidth(), sh = src.getHeight();
        float cw, ch;
        if (sw / (float) sh > aspect) { ch = sh; cw = sh * aspect; } else { cw = sw; ch = sw / aspect; }
        float left = clamp(k.fx * sw - cw / 2f, 0, sw - cw);
        float topY = clamp(k.fy * sh - ch * 0.42f, 0, sh - ch);
        pivX = clamp((k.fx * sw - left) / cw, 0.2f, 0.8f) * bw;
        pivY = clamp((k.fy * sh - topY) / ch, 0.2f, 0.8f) * bh;

        float over = k.motion == 2 ? 1f : 1.12f;   // extra pixels so the zoom stays sharp
        int pw = Math.max(2, Math.round(bw * S * over)), ph = Math.max(2, Math.round(bh * S * over));
        // shrink in halves first when the photo is much bigger (keeps it smooth, not grainy)
        BufferedImage part = src.getSubimage(Math.round(left), Math.round(topY),
                Math.max(1, Math.min(sw - Math.round(left), Math.round(cw))), Math.max(1, Math.min(sh - Math.round(topY), Math.round(ch))));
        while (part.getWidth() > pw * 2 && part.getHeight() > ph * 2)
            part = Gfx.scaled(part, part.getWidth() / 2, part.getHeight() / 2);
        pic = Gfx.scaled(part, pw, ph);
        grade(pic);
        if (oval) {
            int ow = Math.round(box.width * S), oh = Math.round(box.height * S);
            ovalMask = Gfx.image(ow, oh);
            Graphics2D m = Gfx.g(ovalMask);
            m.setColor(java.awt.Color.WHITE);
            m.fill(new Ellipse2D.Float(0, 0, ow, oh));
            m.dispose();
            ovalTmp = Gfx.image(ow, oh);
        }
    }

    /** Colour treatment: black & white, sepia on paper, a slightly richer cinematic grade otherwise. */
    private void grade(BufferedImage img) {
        float[] m;   // 4 × 5, like Android's ColorMatrix (rgb rows)
        if (k.bw || k.style == 3) {
            m = saturation(0);
            if (k.style == 3) m = concat(new float[]{1.0f, 0, 0, 0, 28, 0, 0.92f, 0, 0, 14, 0, 0, 0.76f, 0, -6, 0, 0, 0, 1, 0}, m);
        } else {
            m = saturation(0.92f);
        }
        float con = 1.08f, off = 128 * (1 - con);
        m = concat(new float[]{con, 0, 0, 0, off, 0, con, 0, 0, off, 0, 0, con, 0, off, 0, 0, 0, 1, 0}, m);
        int[] px = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < px.length; i++) {
            int p = px[i], a = p >>> 24;
            if (a == 0) continue;
            int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
            if (a < 255) { r = r * 255 / a; g = g * 255 / a; b = b * 255 / a; }
            int nr = c8(m[0] * r + m[1] * g + m[2] * b + m[4]);
            int ng = c8(m[5] * r + m[6] * g + m[7] * b + m[9]);
            int nb = c8(m[10] * r + m[11] * g + m[12] * b + m[14]);
            if (a < 255) { nr = nr * a / 255; ng = ng * a / 255; nb = nb * a / 255; }
            px[i] = (a << 24) | (nr << 16) | (ng << 8) | nb;
        }
    }

    private static int c8(float v) { return v <= 0 ? 0 : v >= 255 ? 255 : (int) v; }

    private static float[] saturation(float s) {
        float ir = (1 - s) * 0.213f, ig = (1 - s) * 0.715f, ib = (1 - s) * 0.072f;
        return new float[]{ir + s, ig, ib, 0, 0, ir, ig + s, ib, 0, 0, ir, ig, ib + s, 0, 0, 0, 0, 0, 1, 0};
    }

    /** a × b (b applied first), as Android's postConcat(a) on b. */
    private static float[] concat(float[] a, float[] b) {
        float[] o = new float[20];
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                float v = 0;
                for (int k = 0; k < 4; k++) v += a[r * 5 + k] * b[k * 5 + c];
                o[r * 5 + c] = v;
            }
            float t = a[r * 5 + 4];
            for (int k = 0; k < 4; k++) t += a[r * 5 + k] * b[k * 5 + 4];
            o[r * 5 + 4] = t;
        }
        return o;
    }

    private void drawPhoto(Graphics2D g, float t) {
        if (pic == null) return;
        float d = duration();
        float u = d <= 0 ? 0 : Math.min(1, t / d);
        float z;
        switch (k.motion) {
            case 1: z = 1.10f - 0.10f * smooth(u); break;
            case 2: z = 1f; break;
            default: z = 1f + 0.10f * smooth(u);
        }
        float over = k.motion == 2 ? 1f : 1.12f;
        float sc = z / over;    // pic pixels → output pixels
        AffineTransform m = new AffineTransform();
        m.translate((box.x + pivX * (1 - z)) * S, (box.y + pivY * (1 - z)) * S);
        m.scale(sc, sc);
        if (oval) {   // drawn into the box, then cut to a soft-edged oval
            Graphics2D o = Gfx.g(ovalTmp);
            o.setComposite(AlphaComposite.Clear);
            o.fillRect(0, 0, ovalTmp.getWidth(), ovalTmp.getHeight());
            o.setComposite(AlphaComposite.SrcOver);
            AffineTransform m2 = new AffineTransform();
            m2.translate(-box.x * S, -box.y * S);
            m2.concatenate(m);
            o.drawImage(pic, m2, null);
            o.setComposite(AlphaComposite.DstIn);
            o.drawImage(ovalMask, 0, 0, null);
            o.dispose();
            g.drawImage(ovalTmp, Math.round(box.x * S), Math.round(box.y * S), null);
        } else {
            Shape old = g.getClip();
            g.clip(new Rectangle2D.Float(box.x * S, box.y * S, box.width * S, box.height * S));
            g.drawImage(pic, m, null);
            g.setClip(old);
        }
    }

    // ================================================================== layers

    private void rect(Graphics2D c, float l, float t, float r, float b) { c.fill(new Rectangle2D.Float(l, t, r - l, b - t)); }

    /** Under the photo: plain colours, paper, panels (layout units). */
    private void drawBase(Graphics2D cv) {
        if (video != null) { cv.setColor(java.awt.Color.BLACK); rect(cv, 0, 0, LW, LH); return; }
        if (scene != null) { scene.drawStatic(cv); return; }
        switch (k.style) {
            case 1:
                cv.setColor(Gfx.c(0xFFEDECE8));
                rect(cv, 0, 0, LW, LH);
                if (k.photo == null) { cv.setColor(Gfx.c(0xFF2B2A28)); cv.fill(box); }
                break;
            case 3: paper(cv); break;
            case 4: {
                cv.setColor(Gfx.c(0xFF09090B));
                rect(cv, 0, 0, LW, LH);
                cv.setPaint(Scene.rad(LW / 2, LH * 0.38f, LW * 0.9f, 0x22E8B86D, 0x00000000));
                rect(cv, 0, 0, LW, LH);
                break;
            }
            default: {
                // no photo: a deep, quiet gradient instead
                cv.setPaint(Scene.lin(0, 0, LW, LH, new int[]{0xFF1B2030, 0xFF2E2433, 0xFF0E0F14}, null));
                rect(cv, 0, 0, LW, LH);
            }
        }
    }

    private void paper(Graphics2D cv) {
        cv.setColor(Gfx.c(0xFFEFE6D2));
        rect(cv, 0, 0, LW, LH);
        Random r = new Random(7);
        for (int i = 0; i < 9000; i++) {       // fibres and specks
            cv.setColor(Gfx.c(r.nextBoolean() ? 0x10503A1E : 0x12FFFFFF));
            float x = r.nextFloat() * LW, y = r.nextFloat() * LH, s = 0.8f + r.nextFloat() * 2.2f;
            cv.fill(new Ellipse2D.Float(x - s, y - s, 2 * s, 2 * s));
        }
        cv.setPaint(Scene.rad(LW / 2, LH * 0.45f, LH * 0.75f, new int[]{0x00000000, 0x00000000, 0x55705430}, new float[]{0f, 0.55f, 1f}));
        rect(cv, 0, 0, LW, LH);
    }

    /** Over the photo: shading, card, frames, the text. At t = huge everything is in its final place. g is in output pixels. */
    private void drawTop(Graphics2D g, float t) {
        Graphics2D cv = (Graphics2D) g.create();   // the same, in layout units
        cv.scale(S, S);
        boolean still = k.reveal == 2;
        float cardIn = still ? 1 : smooth((t - 0.15f) / 0.6f);
        float lineStart = still ? -100 : (k.style == 0 ? 0.55f : 0.35f);
        float per = lines.size() <= 1 ? 0 : Math.min(0.45f, 2.0f / lines.size());
        if (k.reveal == 1) per = 0;
        float textEnd = lineStart + per * Math.max(0, lines.size() - 1) + 0.7f;

        switch (k.style) {
            case 0: {
                shade(cv, 0.35f, 0.55f);
                if (cardS != null) blit(g, cardS, (1 - cardIn) * 70, cardIn);
                break;
            }
            case 1: {
                if (box != null && k.photo != null) {
                    // darken the photo a touch
                    cv.setColor(Gfx.c(Gfx.alpha(0xFF000000, k.dark * 0.6f)));
                    cv.fill(box);
                }
                if (markS != null) blit(g, markS, 0, still ? 1 : smooth((t - 0.1f) / 0.5f));
                break;
            }
            case 2: {
                cv.setColor(Gfx.c(Gfx.alpha(0xFF000000, 0.18f + k.dark * 0.5f)));
                rect(cv, 0, 0, LW, LH);
                cv.setPaint(Scene.lin(0, LH * 0.25f, 0, LH, new int[]{0x00000000, 0x99000000, 0xE6000000}, new float[]{0, 0.55f, 1}));
                rect(cv, 0, 0, LW, LH);
                cv.setPaint(Scene.rad(LW / 2, LH / 2, LH * 0.72f, new int[]{0x00000000, 0x00000000, 0x80000000}, new float[]{0, 0.6f, 1}));
                rect(cv, 0, 0, LW, LH);
                break;
            }
            case 3: {
                if (box != null) {
                    float a = still ? 1 : smooth(t / 0.6f);
                    Ellipse2D.Float e = new Ellipse2D.Float(box.x, box.y, box.width, box.height);
                    cv.setColor(Gfx.c(Gfx.alpha(0xFF000000, k.dark * 0.4f * a)));
                    if (oval) cv.fill(e);
                    cv.setColor(Gfx.c(Gfx.alpha(0xFF6B5530, a)));
                    cv.setStroke(new BasicStroke(6));
                    cv.draw(e);
                    cv.setStroke(new BasicStroke(2));
                    cv.draw(new Ellipse2D.Float(box.x - 18, box.y - 18, box.width + 36, box.height + 36));
                }
                break;
            }
            case 4: {
                if (box != null) {
                    cv.setColor(Gfx.c(Gfx.alpha(0xFF000000, k.dark * 0.5f)));
                    if (oval) cv.fill(new Ellipse2D.Float(box.x, box.y, box.width, box.height));
                    cv.setStroke(new BasicStroke(5));
                    cv.setColor(Gfx.c(Gfx.alpha(GOLD, still ? 1 : smooth(t / 0.6f))));
                    cv.draw(new Ellipse2D.Float(box.x - 14, box.y - 14, box.width + 28, box.height + 28));
                }
                break;
            }
        }

        if (video != null && !lines.isEmpty()) {   // a soft veil behind the words so they read on any footage
            float top0 = lineTop.get(0) - 120, bot = nameY + 140;
            float cy = (top0 + bot) / 2, ry = (bot - top0) / 2 + 160;
            int col = sceneLight ? 0xFFF4EFE6 : 0xFF000000;
            cv.setPaint(Scene.rad(LW / 2, cy, Math.max(LW * 0.75f, ry),
                    new int[]{Gfx.alpha(col, 0.45f), Gfx.alpha(col, 0.25f), Gfx.alpha(col, 0)}, new float[]{0, 0.55f, 1}));
            rect(cv, 0, Math.max(0, cy - ry * 1.4f), LW, Math.min(LH, cy + ry * 1.4f));
        }
        if (k.style == 5 && !lines.isEmpty()) {   // a small ornament above the quote
            float a = still ? 1 : smooth((t - 0.1f) / 0.6f);
            cv.setColor(Gfx.c(Gfx.alpha(textColor, 0.75f * a)));
            cv.setStroke(new BasicStroke(2.2f));
            float oy = lineTop.get(0) - 40, cx = LW / 2;
            cv.draw(new Line2D.Float(cx - 70, oy, cx - 16, oy));
            cv.draw(new Line2D.Float(cx + 16, oy, cx + 70, oy));
            Path2D.Float d = new Path2D.Float();
            d.moveTo(cx, oy - 9); d.lineTo(cx + 8, oy); d.lineTo(cx, oy + 9); d.lineTo(cx - 8, oy); d.closePath();
            cv.fill(d);
        }

        // the quote, one line at a time
        float cardDy = k.style == 0 ? (1 - cardIn) * 70 : 0;
        for (int i = 0; i < lines.size(); i++) {
            float a = still ? 1 : smooth((t - lineStart - i * per) / 0.7f);
            if (a <= 0) continue;
            blit(g, lines.get(i), (1 - a) * 26 + cardDy, a);
        }

        // the name (and the source), with a thin line in the dark styles
        float na = still ? 1 : smooth((t - textEnd - 0.1f) / 0.6f);
        if (na > 0 && nameS != null) {
            if (k.style == 2 || k.style == 4) {
                cv.setColor(Gfx.c(Gfx.alpha(GOLD, na)));
                cv.setStroke(new BasicStroke(3));
                float w = 90 * na;
                cv.draw(new Line2D.Float(LW / 2 - w / 2, nameY - 38, LW / 2 + w / 2, nameY - 38));
            }
            blit(g, nameS, cardDy, na);
            blit(g, sourceS, cardDy, na);
        }

        blit(g, handleS, 0, 1);
        cv.dispose();
    }

    /** Top and bottom shading, plus the "darkness" slider. */
    private void shade(Graphics2D cv, float topA, float botA) {
        if (k.photo == null) return;
        cv.setColor(Gfx.c(Gfx.alpha(0xFF000000, k.dark * 0.6f)));
        rect(cv, 0, 0, LW, LH);
        cv.setPaint(Scene.lin(0, 0, 0, 520, Gfx.alpha(0xFF000000, topA), 0x00000000));
        rect(cv, 0, 0, LW, 520);
        cv.setPaint(Scene.lin(0, LH - 900, 0, LH, 0x00000000, Gfx.alpha(0xFF000000, botA)));
        rect(cv, 0, LH - 900, LW, LH);
    }

    private static float clamp(float v, float a, float b) { return Math.max(a, Math.min(b, v)); }

    static float smooth(float v) {
        float x = clamp(v, 0, 1);
        return x * x * x * (x * (x * 6 - 15) + 10);   // smoother-step
    }
}
