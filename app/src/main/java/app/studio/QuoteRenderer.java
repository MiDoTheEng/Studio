package app.studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Random;

/**
 * Draws one quote video frame. Everything is laid out on a 1080-wide canvas and scaled to the encoder's size.
 * What never changes (paper, panels, the finished text) is drawn once and reused, so each frame is just the moving
 * photo plus one or two ready layers: that is what makes rendering fast.
 */
final class QuoteRenderer {
    /** Everything the person can choose on the design screen. */
    static final class Look {
        int style = 0;            // 0 card, 1 photo + text, 2 cinematic, 3 classic paper, 4 dark, 5 moving scene
        int scene = 0;            // which moving scene (style 5), see Scene.NAMES
        java.io.File clip;        // a real filmed background (style 5); null = the drawn scene
        app.studio.Layout lay;    // where the words and the picture sit (place-things screen); null = as designed
        int font = -1;            // -1 = the style's own font
        int card = 0;             // card colour (style 0)
        int cardColor = 0;        // your own card colour (RGB); 0 = the preset above
        int cardAlpha = 100;      // how solid the card is, 30..100 %
        int motion = 0;           // 0 slow zoom in, 1 slow zoom out, 2 still
        int reveal = 2;           // 0 line by line, 1 all together, 2 shown from the first frame (the default)
        int seconds = 0;          // 0 = by the quote's length
        float textScale = 1f, dark = 0.25f;
        float cardPos = 0.78f;    // card style, up/down: 0 = touching the top … 1 = touching the bottom
        float cardX = 0.5f;       // card style, left/right: 0 = touching the left edge … 1 = the right edge
        boolean bw = false, showSource = false;
        String text = "", person = "", source = "", lang = "ar", handle = "";
        Bitmap photo;             // null = no photo
        float fx = 0.5f, fy = 0.4f;

        boolean ar() { return lang.equals("ar"); }

        int durationSec() {
            if (seconds > 0) return seconds;
            int words = text.trim().isEmpty() ? 0 : text.trim().split("\\s+").length;
            return Math.max(7, Math.min(16, Math.round(4.5f + words * 0.3f)));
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
    /** Ready colours for the card (your own colour). */
    static final int[] CARD_SWATCH = {0xFFEBE1C9, 0xFFF7F5F0, 0xFFF3D9C4, 0xFFE9D8A6, 0xFFD9E4D0, 0xFFCFE0E8, 0xFFE6D3E3,
            0xFF7A1F1F, 0xFF5C3A21, 0xFF1F3B2E, 0xFF1B2A44, 0xFF2D2140, 0xFF3A3A3A, 0xFF121214};

    private boolean cardLight() {
        int c = k.cardColor != 0 ? k.cardColor : CARD_BG[k.card];
        if (k.cardColor == 0 && k.card == 2) return false;
        double l = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0;
        return l > 0.55;
    }

    private int cardBg() {
        int base = k.cardColor != 0 ? (0xFF000000 | k.cardColor) : CARD_BG[k.card];
        int a = Math.round(Color.alpha(base) * Math.max(30, Math.min(100, k.cardAlpha)) / 100f);
        return (base & 0x00FFFFFF) | (a << 24);
    }

    private int cardTxt() {
        if (k.cardColor == 0) return CARD_TXT[k.card];
        return cardLight() ? 0xFF1A1714 : 0xFFF4F0E8;
    }

    private int cardNameColor() {
        if (k.cardColor == 0) return CARD_NAME[k.card];
        return cardLight() ? 0xFF9A2A1E : 0xFFE8B86D;
    }

    static final float LW = 1080f;
    static final int FPS = 30;

    private static final HashMap<String, Typeface> FONTS = new HashMap<>();

    private final Look k;
    final int W, H;
    private final float S, LH;          // output pixels per layout unit, layout height
    private final Context c;

    // layers
    private Bitmap base, top;            // below the photo / above it (final state)
    private Bitmap pic;                  // the photo, cropped to its box (a little larger, for the zoom)
    private RectF box;                   // photo box (layout units)
    private Path boxClip;                // non-rectangular photo box (oval / circle)
    private float pivX, pivY;            // zoom centre inside the box (layout units)
    private final Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    // text
    private final List<StaticLayout> lines = new ArrayList<>();
    private final List<Float> lineY = new ArrayList<>();
    private float textX, nameY, nameX, sourceY;
    private StaticLayout nameL, sourceL, markL;
    private float markX, markY;
    private RectF card;
    private Scene scene;                 // style 5, drawn
    private FrameSource video;           // style 5, real footage
    private final Matrix videoM = new Matrix();
    private boolean sceneLight;          // light background → dark text
    private float sceneTextY = 0.5f;
    private int textColor;
    private float animEnd;

    QuoteRenderer(Context c, Look k, int w, int h) {
        this.c = c;
        this.k = k;
        this.W = w;
        this.H = h;
        this.S = w / LW;
        this.LH = h / S;
        if (k.style == 5) {
            if (k.clip != null && k.clip.exists()) {
                try { video = new FrameSource(k.clip); } catch (Exception e) { video = null; }
            }
            if (video != null) {
                sceneLight = isLight(video.still(Math.min(3f, k.durationSec() / 2f)));
                sceneTextY = 0.5f;
                float sc = Math.max(W / (float) video.width, H / (float) video.height);   // fill the whole frame
                videoM.setScale(sc, sc);
                videoM.postTranslate((W - video.width * sc) / 2f, (H - video.height * sc) / 2f);
            } else {
                scene = new Scene(k.scene, LW, LH, Math.abs((k.text + k.person).hashCode()));
                sceneLight = scene.light();
                sceneTextY = scene.textY();
            }
        }
        layout();
        preparePhoto();
        base = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas b = new Canvas(base);
        b.scale(S, S);
        drawBase(b);
        top = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas t = new Canvas(top);
        t.scale(S, S);
        drawTop(t, 1e9f);
    }

    void release() {
        if (base != null) base.recycle();
        if (top != null) top.recycle();
        if (pic != null) pic.recycle();
        if (scene != null) scene.release();
        if (video != null) video.release();
        if (comp != null) comp.release();
    }

    /** Is the middle of this frame (where the quote goes) light? */
    private static boolean isLight(Bitmap b) {
        if (b == null) return false;
        Bitmap s = Bitmap.createScaledBitmap(b, 36, 64, true);
        long sum = 0;
        int n = 0;
        for (int y = 20; y < 44; y++) for (int x = 4; x < 32; x++) {
            int c = s.getPixel(x, y);
            sum += (299 * Color.red(c) + 587 * Color.green(c) + 114 * Color.blue(c)) / 1000;
            n++;
        }
        if (s != b) s.recycle();
        b.recycle();
        return sum / (float) n > 150;
    }

    float duration() { return k.durationSec(); }

    /** The card's height as a share of the frame (0 when there is no card). */
    float cardHeightFrac() { return card == null ? 0 : card.height() / LH; }

    /** The card's box in 0..1 of the frame (null when the style has no card). */
    RectF cardBox() { return card == null ? null : new RectF(card.left / LW, card.top / LH, card.right / LW, card.bottom / LH); }

    /** Layers for the live preview: 0 everything, 1 everything except the card, 2 only the card (with its words). */
    int layer = 0;

    /** Shadow room around the card in its own picture (layout units). */
    static final float CARD_PAD = 60;

    /** The card alone, in its own picture with room for its shadow, w pixels per 1080 layout units. */
    Bitmap cardPicture(float pxPerUnit) {
        if (card == null) return null;
        int bw = Math.max(2, Math.round((card.width() + CARD_PAD * 2) * pxPerUnit));
        int bh = Math.max(2, Math.round((card.height() + CARD_PAD * 2) * pxPerUnit));
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.scale(pxPerUnit, pxPerUnit);
        cv.translate(CARD_PAD - card.left, CARD_PAD - card.top);
        int old = layer;
        layer = 2;
        drawTop(cv, 1e9f);
        layer = old;
        return b;
    }

    /** The whole frame at time t (seconds). */
    void draw(Canvas cv, float t) {
        if (layer != 0) {   // preview layers: the background without the card (the card is drawn on its own)
            drawBg(cv, t);
            cv.save();
            cv.scale(S, S);
            drawTop(cv, 1e9f);
            cv.restore();
            return;
        }
        if (part != 2) drawBg(cv, t);
        cv.save();
        if (part != 0) {   // the place-things screen: picture with its shading (1), or the words alone (2)
            cv.scale(S, S);
            drawTop(cv, 1e9f);
            cv.restore();
            return;
        }
        if (t >= animEnd || k.reveal == 2) {
            cv.drawBitmap(top, 0, 0, null);
        } else {
            cv.scale(S, S);
            drawTop(cv, t);
        }
        cv.restore();
    }

    /** For the place-things screen: 0 whole frame, 1 background only, 2 words only. */
    int part = 0;
    private app.studio.Layout.Compositor comp;

    /** Everything under the words, with the picture layout you chose (area, zoom, which part shows). */
    private void drawBg(Canvas cv, float t) {
        if (part != 0 || k.lay == null || k.lay.plainPicture()) { drawBgRaw(cv, t); return; }
        if (comp == null) comp = new app.studio.Layout.Compositor(W, H);
        comp.draw(cv, k.lay, cc -> drawBgRaw(cc, t));
    }

    private void drawBgRaw(Canvas cv, float t) {
        boolean covered = pic != null && boxClip == null && box.left <= 0 && box.top <= 0 && box.right >= LW && box.bottom >= LH;
        if (!covered) cv.drawBitmap(base, 0, 0, null);
        drawPhoto(cv, t);
        if (video != null) {   // real footage, filling the whole frame
            Bitmap f = video.at(t);
            if (f != null) cv.drawBitmap(f, videoM, fp);
        } else if (scene != null) {   // the moving part of the scene (snow, flame, rain…)
            cv.save();
            cv.scale(S, S);
            scene.drawFrame(cv, t);
            cv.restore();
        }
    }

    // ================================================================== fonts

    static Typeface font(Context c, String spec) {
        synchronized (FONTS) {
            Typeface f = FONTS.get(spec);
            if (f != null) return f;
            try {
                String[] p = spec.split(":");
                if (p.length > 1) f = new Typeface.Builder(c.getAssets(), "fonts/" + p[0]).setFontVariationSettings("'wght' " + p[1]).build();
                else f = Typeface.createFromAsset(c.getAssets(), "fonts/" + p[0]);
            } catch (Exception e) {
                f = Typeface.DEFAULT_BOLD;
            }
            FONTS.put(spec, f);
            return f;
        }
    }

    private Typeface quoteFont() {
        int i = k.font >= 0 ? k.font : STYLE_FONT[k.style][k.ar() ? 0 : 1];
        String[] specs = k.ar() ? FONT_AR_SPEC : FONT_EN_SPEC;
        return font(c, specs[Math.min(i, specs.length - 1)]);
    }

    private Typeface nameFont() {
        return k.ar() ? font(c, "Cairo.ttf:700") : font(c, k.style == 1 ? "LibreBaskerville.ttf:700" : "Lora.ttf:700");
    }

    // ================================================================== layout

    /** Card: fill each line before breaking (fewest lines); other looks: even lines. */
    private static int strategy = Layout.BREAK_STRATEGY_BALANCED;

    private static StaticLayout make(String s, TextPaint p, int width, Layout.Alignment al, boolean rtl, float spacing) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), p, Math.max(10, width))
                .setAlignment(al)
                .setTextDirection(rtl ? TextDirectionHeuristics.RTL : TextDirectionHeuristics.LTR)
                .setLineSpacing(0, spacing)
                .setIncludePad(false)
                .setBreakStrategy(strategy)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .build();
    }

    /** Biggest size from `start` down to `min` whose layout fits in maxH. */
    private StaticLayout fit(TextPaint p, float start, float min, int width, float maxH, Layout.Alignment al, float spacing) {
        float sz = start * k.textScale;
        StaticLayout l;
        while (true) {
            p.setTextSize(sz);
            l = make(k.text, p, width, al, k.ar(), spacing);
            if (l.getHeight() <= maxH || sz <= min) return l;
            sz -= 2;
        }
    }

    private void layout() {
        boolean ar = k.ar();
        boolean cardLook = k.style != 1 && k.style != 2 && k.style != 3 && k.style != 4 && k.style != 5;
        strategy = cardLook ? Layout.BREAK_STRATEGY_SIMPLE : Layout.BREAK_STRATEGY_BALANCED;
        // the card: one flowing paragraph (line breaks from the source would make short broken lines)
        if (cardLook && k.text != null) k.text = k.text.replaceAll("\\s*\\n\\s*", " ").trim();
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        tp.setTypeface(quoteFont());
        float spacing = ar ? 1.32f : 1.18f;
        Layout.Alignment start = Layout.Alignment.ALIGN_NORMAL, center = Layout.Alignment.ALIGN_CENTER, end = Layout.Alignment.ALIGN_OPPOSITE;
        StaticLayout main;
        float textTop;
        float bottomSafe = LH - 400;     // Shorts puts its buttons and caption over the bottom of the screen

        TextPaint np = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        np.setTypeface(nameFont());
        TextPaint sp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        sp.setTypeface(font(c, ar ? "Cairo.ttf:500" : "Lora.ttf:400"));
        sp.setTextSize(30);
        String name = k.person.trim();
        String src = k.showSource ? k.source.trim() : "";

        switch (k.style) {
            case 1: {   // photo on top, light panel with big text (the Hemingway look)
                float photoH = Math.round(LH * 0.49f);
                box = new RectF(0, 0, LW, photoH);
                int tw = 960;
                textX = 60;
                textColor = 0xFF111111;
                main = fit(tp, ar ? 82 : 86, 44, tw, (bottomSafe - photoH) - 260, start, spacing);
                markL = null;
                TextPaint mp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
                mp.setTypeface(font(c, "LibreBaskerville.ttf:700"));
                mp.setTextSize(150);
                mp.setColor(0xFF111111);
                markL = make(ar ? "”" : "“", mp, 200, Layout.Alignment.ALIGN_NORMAL, false, 1f);
                markX = ar ? LW - 60 - markL.getLineWidth(0) : 50;
                markY = photoH + 30;
                textTop = photoH + 150;
                np.setTextSize(ar ? 46 : 44);
                np.setColor(0xFF111111);
                nameL = make((ar ? "— " : "– ") + name, np, tw, end, ar, 1f);
                break;
            }
            case 2: {   // cinematic: full photo, centred white text
                box = new RectF(0, 0, LW, LH);
                int tw = 900;
                textX = 90;
                textColor = 0xFFFFFFFF;
                main = fit(tp, ar ? 76 : 78, 42, tw, 760, center, spacing);
                float block = main.getHeight() + 150;
                textTop = Math.max(320, (LH * 0.5f) - block / 2f - 40);
                np.setTextSize(ar ? 40 : 34);
                np.setColor(Ui.VIDEO_GOLD);
                if (!ar) np.setLetterSpacing(0.18f);
                nameL = make(ar ? name : name.toUpperCase(), np, tw, center, ar, 1f);
                break;
            }
            case 3: {   // classic paper with an oval portrait
                textColor = 0xFF3A2A18;
                int tw = 900;
                textX = 90;
                boolean hasPic = k.photo != null;
                float ovalTop = 250, ovalH = hasPic ? 620 : 0;
                if (hasPic) {
                    box = new RectF(LW / 2 - 250, ovalTop, LW / 2 + 250, ovalTop + ovalH);
                    boxClip = new Path();
                    boxClip.addOval(box, Path.Direction.CW);
                }
                float avail = bottomSafe - (hasPic ? ovalTop + ovalH + 70 : 380) - 150;
                main = fit(tp, ar ? 66 : 64, 38, tw, avail, center, spacing);
                textTop = hasPic ? ovalTop + ovalH + 80 : Math.max(380, LH * 0.45f - main.getHeight() / 2f);
                np.setTextSize(ar ? 42 : 38);
                np.setColor(0xFF7A2E1E);
                nameL = make("—  " + name + "  —", np, tw, center, ar, 1f);
                break;
            }
            case 4: {   // dark: round portrait, white text
                textColor = 0xFFF4F1EA;
                int tw = 900;
                textX = 90;
                boolean hasPic = k.photo != null;
                if (hasPic) {
                    box = new RectF(LW / 2 - 210, 300, LW / 2 + 210, 720);
                    boxClip = new Path();
                    boxClip.addOval(box, Path.Direction.CW);
                }
                float avail = bottomSafe - (hasPic ? 800 : 380) - 150;
                main = fit(tp, ar ? 68 : 66, 38, tw, avail, center, spacing);
                textTop = hasPic ? 810 : Math.max(380, LH * 0.47f - main.getHeight() / 2f);
                np.setTextSize(ar ? 40 : 34);
                np.setColor(Ui.VIDEO_GOLD);
                if (!ar) np.setLetterSpacing(0.15f);
                nameL = make(ar ? name : name.toUpperCase(), np, tw, center, ar, 1f);
                break;
            }
            case 5: {   // a moving scene, the quote calm and centred, a small ornament above it
                boolean lightScene = sceneLight;
                textColor = lightScene ? 0xFF2B2622 : 0xFFF2EBDD;
                int tw = 860;
                textX = 110;
                main = fit(tp, ar ? 62 : 58, 36, tw, 620, center, spacing);
                float mid = LH * sceneTextY;
                textTop = Math.max(300, Math.min(bottomSafe - main.getHeight() - 140, mid - main.getHeight() / 2f));
                np.setTypeface(ar ? font(c, "NotoNaskhArabic.ttf:500") : font(c, "LibreBaskerville.ttf:400"));
                np.setTextSize(ar ? 40 : 40);
                np.setColor(lightScene ? 0xFF3A332D : 0xFFE6DCCB);
                nameL = make((ar ? "— " : "-") + name, np, tw, center, ar, 1f);
                break;
            }
            default: {  // card over a full photo (the most common look)
                box = new RectF(0, 0, LW, LH);
                // same card size; as many words per line as fit, so the fewest lines
                int cw = 940, pad = 44;
                int tw = cw - pad * 2;
                textColor = cardTxt();
                main = fit(tp, ar ? 56 : 50, 34, tw, 640, start, spacing);
                np.setTextSize(ar ? 38 : 34);
                np.setColor(cardNameColor());
                nameL = make(name, np, tw, end, ar, 1f);
                float srcH = src.isEmpty() ? 0 : 44;
                float ch = 52 + main.getHeight() + 34 + nameL.getHeight() + srcH + 40;
                // where the card sits: anywhere, right up to every edge of the frame
                float cTop = Math.max(0, LH - ch) * Math.max(0f, Math.min(1f, k.cardPos));
                float cLeft = Math.max(0, LW - cw) * Math.max(0f, Math.min(1f, k.cardX));
                card = new RectF(cLeft, cTop, cLeft + cw, cTop + ch);
                textX = card.left + pad;
                textTop = card.top + 52;
                break;
            }
        }
        tp.setColor(textColor);

        // one layout per line, so every line can come in on its own
        lines.clear();
        lineY.clear();
        for (int i = 0; i < main.getLineCount(); i++) {
            String s = k.text.substring(main.getLineStart(i), main.getLineEnd(i)).trim();
            if (s.isEmpty()) continue;
            StaticLayout one = make(s, tp, main.getWidth(), main.getAlignment(), ar, 1f);
            lines.add(one);
            lineY.add(textTop + main.getLineBaseline(i) - one.getLineBaseline(0));
        }
        float textBottom = textTop + main.getHeight();
        nameX = textX;
        if (k.style == 2 || k.style == 4) nameY = textBottom + 90;
        else if (k.style == 5) nameY = textBottom + 40;
        else if (k.style == 3) nameY = textBottom + 50;
        else nameY = textBottom + (k.style == 1 ? 40 : 34);
        if (!src.isEmpty()) {
            sp.setColor(k.style == 0 ? Ui.alpha(cardTxt(), 0.6f) : k.style == 1 || k.style == 3 ? 0x99111111 : 0xB3FFFFFF);
            Layout.Alignment al = nameL.getAlignment();
            sourceL = make(src, sp, nameL.getWidth(), al, ar, 1f);
            sourceY = nameY + nameL.getHeight() + 10;
        }

        float per = lines.size() <= 1 ? 0 : Math.min(0.45f, 2.0f / lines.size());
        animEnd = 0.55f + per * Math.max(0, lines.size() - 1) + 0.7f + 0.2f + 0.6f;
    }

    // ================================================================== photo

    private void preparePhoto() {
        if (k.photo == null || box == null) return;
        Bitmap src = k.photo;
        float bw = box.width(), bh = box.height();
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
        pic = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(pic);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        p.setColorFilter(new ColorMatrixColorFilter(grade()));
        cv.drawBitmap(src, new Rect(Math.round(left), Math.round(topY), Math.round(left + cw), Math.round(topY + ch)),
                new RectF(0, 0, pw, ph), p);
    }

    /** Colour treatment: the photo's own colours (just a touch of contrast), or black & white if you pick it. */
    private ColorMatrix grade() {
        ColorMatrix m = new ColorMatrix();
        if (k.bw) {
            m.setSaturation(0);
            if (k.style == 3) {   // classic in black & white: old sepia print
                m.postConcat(new ColorMatrix(new float[]{
                        1.0f, 0, 0, 0, 28,
                        0, 0.92f, 0, 0, 14,
                        0, 0, 0.76f, 0, -6,
                        0, 0, 0, 1, 0}));
            }
        } else if (k.style == 3) {   // classic in colour: the real colours, a little warm
            m.setSaturation(0.95f);
            m.postConcat(new ColorMatrix(new float[]{1.03f, 0, 0, 0, 6, 0, 1.0f, 0, 0, 3, 0, 0, 0.95f, 0, 0, 0, 0, 0, 1, 0}));
        }
        float con = 1.04f, off = 128 * (1 - con);
        m.postConcat(new ColorMatrix(new float[]{con, 0, 0, 0, off, 0, con, 0, 0, off, 0, 0, con, 0, off, 0, 0, 0, 1, 0}));
        return m;
    }

    private void drawPhoto(Canvas cv, float t) {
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
        Matrix m = new Matrix();
        m.setScale(sc, sc);
        m.postTranslate((box.left + pivX * (1 - z)) * S, (box.top + pivY * (1 - z)) * S);
        cv.save();
        if (boxClip != null) {
            cv.scale(S, S);
            cv.clipPath(boxClip);
            cv.scale(1 / S, 1 / S);
        } else {
            cv.clipRect(box.left * S, box.top * S, box.right * S, box.bottom * S);
        }
        cv.drawBitmap(pic, m, fp);
        cv.restore();
    }

    // ================================================================== layers

    /** Under the photo: plain colours, paper, panels. */
    private void drawBase(Canvas cv) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (video != null) { cv.drawColor(0xFF000000); return; }
        if (scene != null) { scene.drawStatic(cv); return; }
        switch (k.style) {
            case 1:
                cv.drawColor(0xFFEDECE8);
                if (k.photo == null) { p.setColor(0xFF2B2A28); cv.drawRect(box, p); }
                break;
            case 3: paper(cv); break;
            case 4: {
                cv.drawColor(0xFF09090B);
                p.setShader(new RadialGradient(LW / 2, LH * 0.38f, LW * 0.9f, 0x22E8B86D, 0x00000000, Shader.TileMode.CLAMP));
                cv.drawRect(0, 0, LW, LH, p);
                break;
            }
            default: {
                // no photo: a deep, quiet gradient instead
                p.setShader(new LinearGradient(0, 0, LW, LH, new int[]{0xFF1B2030, 0xFF2E2433, 0xFF0E0F14}, null, Shader.TileMode.CLAMP));
                cv.drawRect(0, 0, LW, LH, p);
            }
        }
    }

    private void paper(Canvas cv) {
        cv.drawColor(0xFFEFE6D2);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random r = new Random(7);
        for (int i = 0; i < 9000; i++) {       // fibres and specks
            p.setColor(r.nextBoolean() ? 0x10503A1E : 0x12FFFFFF);
            float x = r.nextFloat() * LW, y = r.nextFloat() * LH, s = 0.8f + r.nextFloat() * 2.2f;
            cv.drawCircle(x, y, s, p);
        }
        p.setShader(new RadialGradient(LW / 2, LH * 0.45f, LH * 0.75f, new int[]{0x00000000, 0x00000000, 0x55705430},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, LW, LH, p);
    }

    /** Over the photo: shading, card, frames, the text. At t = huge everything is in its final place. */
    /**
     * Over the picture. The picture's shading, frames and channel name stay where they are; the words (card, quote,
     * name, ornament) move together when you moved them on the place-things screen.
     */
    private void drawTop(Canvas cv, float t) {
        int mode = part == 1 ? 1 : part == 2 ? 2 : 0;
        boolean shift = mode == 0 && k.style != 0 && k.lay != null && (Math.abs(k.lay.dx) > 0.5f || Math.abs(k.lay.dy) > 0.5f);
        if (!shift) { drawTopMode(cv, t, mode); return; }
        drawTopMode(cv, t, 1);
        cv.save();
        cv.translate(k.lay.dx, k.lay.dy);
        drawTopMode(cv, t, 2);
        cv.restore();
    }

    /** mode 0 everything, 1 only what belongs to the picture (shading, frames), 2 only the words. */
    private void drawTopMode(Canvas cv, float t, int mode) {
        boolean deco = mode != 2, wordsM = mode != 1;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean still = k.reveal == 2;
        float cardIn = still ? 1 : smooth((t - 0.15f) / 0.6f);
        float lineStart = still ? -100 : (k.style == 0 ? 0.55f : 0.35f);
        float per = lines.size() <= 1 ? 0 : Math.min(0.45f, 2.0f / lines.size());
        if (k.reveal == 1) per = 0;
        float textEnd = lineStart + per * Math.max(0, lines.size() - 1) + 0.7f;

        switch (k.style) {
            case 0: {
                if (deco && layer != 2) shade(cv, p, 0.35f, 0.55f);
                if (wordsM && card != null && layer != 1) {
                    float dy = (1 - cardIn) * 70;
                    RectF r = new RectF(card.left, card.top + dy, card.right, card.bottom + dy);
                    Paint cp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    int bg = cardBg();
                    cp.setColor(bg);
                    cp.setAlpha(Math.round(Color.alpha(bg) * cardIn));
                    cv.drawRoundRect(r, 22, 22, cp);
                    if (k.cardColor == 0 && k.card == 3) {   // glass: a thin light edge
                        Paint e = new Paint(Paint.ANTI_ALIAS_FLAG);
                        e.setStyle(Paint.Style.STROKE);
                        e.setStrokeWidth(2);
                        e.setColor(Ui.alpha(0xFFFFFFFF, 0.9f * cardIn));
                        cv.drawRoundRect(r, 22, 22, e);
                    }
                }
                break;
            }
            case 1: {
                if (deco && box != null && k.photo != null) {
                    // darken the photo a touch and soften its lower edge into the panel
                    p.setColor(Ui.alpha(0xFF000000, k.dark * 0.6f));
                    cv.drawRect(box, p);
                }
                if (wordsM && markL != null) {
                    float a = still ? 1 : smooth((t - 0.1f) / 0.5f);
                    markL.getPaint().setAlpha(Math.round(255 * a));
                    cv.save();
                    cv.translate(markX, markY);
                    markL.draw(cv);
                    cv.restore();
                }
                break;
            }
            case 2: {
                if (!deco) break;
                p.setColor(Ui.alpha(0xFF000000, 0.18f + k.dark * 0.5f));
                cv.drawRect(0, 0, LW, LH, p);
                p.setColor(0xFF000000);
                p.setShader(new LinearGradient(0, LH * 0.25f, 0, LH, new int[]{0x00000000, 0x99000000, 0xE6000000},
                        new float[]{0, 0.55f, 1}, Shader.TileMode.CLAMP));
                cv.drawRect(0, 0, LW, LH, p);
                p.setShader(new RadialGradient(LW / 2, LH / 2, LH * 0.72f, new int[]{0x00000000, 0x00000000, 0x80000000},
                        new float[]{0, 0.6f, 1}, Shader.TileMode.CLAMP));
                cv.drawRect(0, 0, LW, LH, p);
                p.setShader(null);
                break;
            }
            case 3: {
                if (deco && box != null) {
                    float a = still ? 1 : smooth(t / 0.6f);
                    p.setColor(Ui.alpha(0xFF000000, k.dark * 0.4f * a));
                    if (boxClip != null) cv.drawPath(boxClip, p);
                    Paint fr = new Paint(Paint.ANTI_ALIAS_FLAG);
                    fr.setStyle(Paint.Style.STROKE);
                    fr.setColor(Ui.alpha(0xFF6B5530, a));
                    fr.setStrokeWidth(6);
                    cv.drawOval(box, fr);
                    fr.setStrokeWidth(2);
                    RectF o = new RectF(box.left - 18, box.top - 18, box.right + 18, box.bottom + 18);
                    cv.drawOval(o, fr);
                }
                break;
            }
            case 4: {
                if (deco && box != null) {
                    p.setColor(Ui.alpha(0xFF000000, k.dark * 0.5f));
                    if (boxClip != null) cv.drawPath(boxClip, p);
                    Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
                    ring.setStyle(Paint.Style.STROKE);
                    ring.setStrokeWidth(5);
                    ring.setColor(Ui.alpha(Ui.VIDEO_GOLD, still ? 1 : smooth(t / 0.6f)));
                    cv.drawOval(new RectF(box.left - 14, box.top - 14, box.right + 14, box.bottom + 14), ring);
                }
                break;
            }
        }

        if (wordsM && video != null && !lines.isEmpty()) {   // a soft veil behind the words so they read on any footage
            float top0 = lineY.get(0) - 120, bot = nameY + 140;
            float cy = (top0 + bot) / 2, ry = (bot - top0) / 2 + 160;
            Paint v = new Paint(Paint.ANTI_ALIAS_FLAG);
            int col = sceneLight ? 0xFFF4EFE6 : 0xFF000000;
            v.setShader(new RadialGradient(LW / 2, cy, Math.max(LW * 0.75f, ry), new int[]{Ui.alpha(col, 0.45f), Ui.alpha(col, 0.25f), Ui.alpha(col, 0)},
                    new float[]{0, 0.55f, 1}, Shader.TileMode.CLAMP));
            cv.drawRect(0, Math.max(0, cy - ry * 1.4f), LW, Math.min(LH, cy + ry * 1.4f), v);
        }
        if (wordsM && k.style == 5 && !lines.isEmpty()) {   // a small ornament above the quote
            float a = still ? 1 : smooth((t - 0.1f) / 0.6f);
            Paint o = new Paint(Paint.ANTI_ALIAS_FLAG);
            o.setColor(Ui.alpha(textColor, 0.75f * a));
            o.setStrokeWidth(2.2f);
            float oy = lineY.get(0) - 40, cx = LW / 2;
            cv.drawLine(cx - 70, oy, cx - 16, oy, o);
            cv.drawLine(cx + 16, oy, cx + 70, oy, o);
            Path d = new Path();
            d.moveTo(cx, oy - 9); d.lineTo(cx + 8, oy); d.lineTo(cx, oy + 9); d.lineTo(cx - 8, oy); d.close();
            cv.drawPath(d, o);
        }

        // the quote, one line at a time
        float cardDy = k.style == 0 ? (1 - cardIn) * 70 : 0;
        boolean words = wordsM && !(k.style == 0 && layer == 1);   // the card's words travel with the card
        for (int i = 0; i < lines.size() && words; i++) {
            float a = still ? 1 : smooth((t - lineStart - i * per) / 0.7f);
            if (a <= 0) continue;
            StaticLayout l = lines.get(i);
            TextPaint tp = l.getPaint();
            tp.setColor(textColor);
            tp.setAlpha(Math.round(255 * a));
            if (k.style == 2 || (k.style == 5 && !sceneLight)) tp.setShadowLayer(18, 0, 4, Ui.alpha(0xFF000000, 0.7f * a));
            else if (k.style == 5) tp.setShadowLayer(14, 0, 0, Ui.alpha(0xFFFFFFFF, 0.55f * a));   // a soft halo on light scenes
            else tp.clearShadowLayer();
            cv.save();
            cv.translate(textX, lineY.get(i) + (1 - a) * 26 + cardDy);
            l.draw(cv);
            cv.restore();
        }

        // the name (and the source), with a thin line in the dark styles
        float na = still ? 1 : smooth((t - textEnd - 0.1f) / 0.6f);
        if (words && na > 0 && nameL != null && !k.person.trim().isEmpty()) {   // (words is false for the picture-only layer)
            if (k.style == 2 || k.style == 4) {
                Paint ln = new Paint(Paint.ANTI_ALIAS_FLAG);
                ln.setColor(Ui.alpha(Ui.VIDEO_GOLD, na));
                ln.setStrokeWidth(3);
                float w = 90 * na;
                cv.drawLine(LW / 2 - w / 2, nameY - 38, LW / 2 + w / 2, nameY - 38, ln);
            }
            int col = nameL.getPaint().getColor();
            nameL.getPaint().setAlpha(Math.round(Color.alpha(col | 0xFF000000) * na));
            cv.save();
            cv.translate(nameX, nameY + cardDy);
            nameL.draw(cv);
            cv.restore();
            if (sourceL != null) {
                int sc = sourceL.getPaint().getColor();
                sourceL.getPaint().setAlpha(Math.round(Color.alpha(sc) * na));
                cv.save();
                cv.translate(nameX, sourceY + cardDy);
                sourceL.draw(cv);
                cv.restore();
                sourceL.getPaint().setColor(sc);
            }
            nameL.getPaint().setColor(col);
        }

        // channel name, small and quiet
        String hd = k.handle.trim();
        if (!hd.isEmpty() && layer != 2 && deco) {
            TextPaint hp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            hp.setTypeface(font(c, "Cairo.ttf:800"));
            hp.setTextSize(30);
            hp.setLetterSpacing(0.12f);
            boolean light = k.style == 3;
            hp.setColor(light ? 0x99412E1A : 0xD9FFFFFF);
            if (!light) hp.setShadowLayer(8, 0, 2, 0x99000000);
            float w = hp.measureText(hd.toUpperCase());
            if (k.style == 1) cv.drawText(hd.toUpperCase(), LW - 50 - w, 120, hp);
            else cv.drawText(hd.toUpperCase(), (LW - w) / 2, 170, hp);
        }
    }

    /** Top and bottom shading, plus the "darkness" slider. */
    private void shade(Canvas cv, Paint p, float topA, float botA) {
        if (k.photo == null) return;
        p.setColor(Ui.alpha(0xFF000000, k.dark * 0.6f));
        cv.drawRect(0, 0, LW, LH, p);
        p.setShader(new LinearGradient(0, 0, 0, 520, Ui.alpha(0xFF000000, topA), 0x00000000, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, LW, 520, p);
        p.setShader(new LinearGradient(0, LH - 900, 0, LH, 0x00000000, Ui.alpha(0xFF000000, botA), Shader.TileMode.CLAMP));
        cv.drawRect(0, LH - 900, LW, LH, p);
        p.setShader(null);
    }

    private static float clamp(float v, float a, float b) { return Math.max(a, Math.min(b, v)); }

    private static float smooth(float v) {
        float x = clamp(v, 0, 1);
        return x * x * x * (x * (x * 6 - 15) + 10);   // smoother-step
    }
}
