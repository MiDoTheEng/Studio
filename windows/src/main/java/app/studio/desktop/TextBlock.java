package app.studio.desktop;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.font.FontRenderContext;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.text.Bidi;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A paragraph laid out in lines — the Windows twin of Android's StaticLayout as the Quotes renderer uses it: a width,
 * an alignment (start / centre / end, where "start" is the right side for Arabic), a line-spacing multiplier, and
 * balanced lines (the words are spread evenly over the lines instead of leaving a lonely word on the last one).
 */
final class TextBlock {
    enum Align { START, CENTER, END }

    static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    final String text;
    final Font font;
    final float width, spacing, tracking;
    final Align align;
    final boolean rtl;
    final List<TextLayout> lines = new ArrayList<>();
    final List<int[]> ranges = new ArrayList<>();          // start, end in text
    final List<Float> baselines = new ArrayList<>();       // from the top of the block
    final List<Float> xs = new ArrayList<>();              // left edge of each line inside the block
    float height;

    TextBlock(String text, Font font, float width, Align align, boolean rtl, float spacing) {
        this(text, font, width, align, rtl, spacing, 0f);
    }

    TextBlock(String text, Font font, float width, Align align, boolean rtl, float spacing, float tracking) {
        this.text = text == null ? "" : text;
        this.font = font;
        this.width = Math.max(10, width);
        this.align = align;
        this.rtl = rtl;
        this.spacing = spacing;
        this.tracking = tracking;
        layout();
    }

    private AttributedString attributed(String s) {
        Map<TextAttribute, Object> a = new HashMap<>();
        a.put(TextAttribute.FONT, font);
        a.put(TextAttribute.RUN_DIRECTION, rtl ? TextAttribute.RUN_DIRECTION_RTL : TextAttribute.RUN_DIRECTION_LTR);
        if (tracking != 0) a.put(TextAttribute.TRACKING, tracking);
        return new AttributedString(s, a);
    }

    /** How many lines the text takes at this width (greedy breaking). */
    private int count(String s, float w) {
        LineBreakMeasurer m = new LineBreakMeasurer(attributed(s).getIterator(), FRC);
        int n = 0;
        while (m.getPosition() < s.length()) {
            int next = m.nextOffset(w);
            if (next <= m.getPosition()) next = m.getPosition() + 1;
            m.setPosition(next);
            n++;
        }
        return n;
    }

    private void layout() {
        lines.clear(); ranges.clear(); baselines.clear(); xs.clear();
        height = 0;
        if (text.isEmpty()) return;
        // each paragraph of the text on its own (a line break the person typed stays a line break)
        String[] paras = text.split("\n", -1);
        int offset = 0;
        List<float[]> metrics = new ArrayList<>();   // ascent, descent per line
        for (String para : paras) {
            if (para.isEmpty()) {   // an empty line keeps its height
                TextLayout tl = new TextLayout(" ", font, FRC);
                lines.add(null);
                ranges.add(new int[]{offset, offset});
                metrics.add(new float[]{tl.getAscent(), tl.getDescent()});
                offset += 1;
                continue;
            }
            // balanced: the narrowest width that still needs the same number of lines
            int n = count(para, width);
            float w = width;
            if (n > 1) {
                float lo = width * 0.45f, hi = width;
                for (int i = 0; i < 12; i++) {
                    float mid = (lo + hi) / 2;
                    if (count(para, mid) <= n) hi = mid; else lo = mid;
                }
                w = Math.min(width, hi + 0.5f);
            }
            AttributedString as = attributed(para);
            LineBreakMeasurer m = new LineBreakMeasurer(as.getIterator(), FRC);
            while (m.getPosition() < para.length()) {
                int start = m.getPosition();
                int next = m.nextOffset(w);
                if (next <= start) next = start + 1;
                TextLayout tl = m.nextLayout(w, next, false);
                if (tl == null) break;
                lines.add(tl);
                ranges.add(new int[]{offset + start, offset + m.getPosition()});
                metrics.add(new float[]{tl.getAscent(), tl.getDescent()});
            }
            offset += para.length() + 1;
        }
        // line heights as on Android: (ascent + descent) × spacing, the extra not added after the last line
        float y = 0;
        for (int i = 0; i < lines.size(); i++) {
            float[] mt = metrics.get(i);
            float lh = mt[0] + mt[1];
            float extra = i < lines.size() - 1 ? lh * (spacing - 1) : 0;
            baselines.add(y + mt[0]);
            y += lh + extra;
            TextLayout tl = lines.get(i);
            float lw = tl == null ? 0 : tl.getVisibleAdvance();
            float x;
            boolean right = (align == Align.START) == rtl;   // start = right for Arabic, end = left
            if (align == Align.CENTER) x = (width - lw) / 2f;
            else if (right) x = width - lw;
            else x = 0;
            // a right-to-left line's visible part starts after its trailing space (on the left)
            if (tl != null && !tl.isLeftToRight()) x -= (tl.getAdvance() - tl.getVisibleAdvance());
            xs.add(x);
        }
        height = y;
    }

    int lineCount() { return lines.size(); }

    float lineWidth(int i) { TextLayout t = lines.get(i); return t == null ? 0 : t.getVisibleAdvance(); }

    String lineText(int i) { int[] r = ranges.get(i); return text.substring(r[0], Math.min(text.length(), r[1])).trim(); }

    /** Draws the block with its top-left at (x, y), in the graphics' current colour. */
    void draw(Graphics2D g, float x, float y) {
        for (int i = 0; i < lines.size(); i++) drawLine(g, i, x, y);
    }

    void drawLine(Graphics2D g, int i, float x, float y) {
        TextLayout tl = lines.get(i);
        if (tl != null) tl.draw(g, x + xs.get(i), y + baselines.get(i));
    }

    /** True when a string has any right-to-left letters (Arabic). */
    static boolean hasRtl(String s) { return s != null && Bidi.requiresBidi(s.toCharArray(), 0, s.length()); }
}
