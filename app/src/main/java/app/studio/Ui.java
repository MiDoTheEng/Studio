package app.studio;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Small, shared building blocks so every screen of every section looks the same. */
public final class Ui {
    static int BG, CARD, CARD2, LINE, GOLD, MUTE, TXT, RED, GREEN, ON;
    /** The gold drawn inside the videos: always the same, whatever colours the screens have. */
    static final int VIDEO_GOLD = 0xFFE8B86D;

    static { colours(); }

    /** Takes the chosen palette (GOLD is its accent). */
    static void colours() { BG = Skin.BG; CARD = Skin.CARD; CARD2 = Skin.FIELD; LINE = Skin.LINE; GOLD = Skin.ACC; MUTE = Skin.MUTE; TXT = Skin.TXT; RED = Skin.RED; GREEN = Skin.GREEN; ON = Skin.ON; }

    private static Typeface reg, bold;

    private Ui() {}

    public static Typeface font(Context c, boolean b) {
        if (reg == null) {
            try {
                reg = new Typeface.Builder(c.getAssets(), "fonts/Cairo.ttf").setFontVariationSettings("'wght' 500").build();
                bold = new Typeface.Builder(c.getAssets(), "fonts/Cairo.ttf").setFontVariationSettings("'wght' 800").build();
            } catch (Exception e) {
                reg = Typeface.DEFAULT;
                bold = Typeface.DEFAULT_BOLD;
            }
        }
        return b ? bold : reg;
    }

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static GradientDrawable round(Context c, int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, r));
        return g;
    }

    static GradientDrawable roundStroke(Context c, int color, int stroke, float r) {
        GradientDrawable g = round(c, color, r);
        g.setStroke(dp(c, 1.2f), stroke);
        return g;
    }

    static View pressable(Context c, View v, android.graphics.drawable.Drawable bg) {
        Skin.press(v, bg);
        return v;
    }

    static TextView text(Context c, String s, float sp, int color, boolean b) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(font(c, b));
        t.setLineSpacing(0, 1.1f);
        return t;
    }

    static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    static void margins(Context c, View v, int l, int t, int r, int b) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        ViewGroup.MarginLayoutParams m = p instanceof ViewGroup.MarginLayoutParams ? (ViewGroup.MarginLayoutParams) p
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        m.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        v.setLayoutParams(m);
    }

    /** Big gold button (primary) or a quiet outlined one. */
    static TextView button(Context c, String s, boolean primary, View.OnClickListener on) {
        TextView t = text(c, s, 15, primary ? ON : TXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14));
        pressable(c, t, primary ? Skin.main(c, 20) : Skin.quiet(c, 20));
        t.setOnClickListener(on);
        return t;
    }

    /** A pill that can be on or off. */
    static TextView chip(Context c, String s, boolean on, View.OnClickListener l) {
        TextView t = text(c, s, 13, on ? ON : TXT, on);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 16), dp(c, 9), dp(c, 16), dp(c, 9));
        pressable(c, t, on ? Skin.main(c, 50) : Skin.quiet(c, 50));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMarginEnd(dp(c, 8));
        t.setLayoutParams(p);
        return t;
    }

    static void setChip(Context c, TextView t, boolean on) {
        t.setTextColor(on ? ON : TXT);
        t.setTypeface(font(c, on));
        pressable(c, t, on ? Skin.main(c, 50) : Skin.quiet(c, 50));
    }

    /** Horizontal scrolling strip of chips. */
    static HorizontalScrollView strip(Context c, LinearLayout inner) {
        HorizontalScrollView h = new HorizontalScrollView(c);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(inner);
        return h;
    }

    static EditText field(Context c, String hint, int lines) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(MUTE);
        e.setTextColor(TXT);
        e.setTextSize(15);
        e.setTypeface(font(c, false));
        e.setBackground(Skin.field(c, 18));
        e.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        if (lines > 1) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(lines);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    /** A labelled slider. */
    static LinearLayout slider(Context c, String label, int max, int value, SeekBar.OnSeekBarChangeListener l) {
        LinearLayout r = row(c);
        TextView t = text(c, label, 13, MUTE, false);
        t.setMinWidth(dp(c, 86));
        r.addView(t);
        SeekBar s = new SeekBar(c);
        s.setMax(max);
        s.setProgress(value);
        s.setProgressTintList(ColorStateList.valueOf(GOLD));
        s.setThumbTintList(ColorStateList.valueOf(GOLD));
        s.setOnSeekBarChangeListener(l);
        r.addView(s, weight(1));
        return r;
    }

    static SeekBar.OnSeekBarChangeListener onRelease(java.util.function.IntConsumer c) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { c.accept(s.getProgress()); }
        };
    }

    static View card(Context c, View inner) {
        inner.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 16));
        inner.setBackground(Skin.card(c, 26));
        return inner;
    }

    static String ago(long t) {
        if (t <= 0) return "لم يُصنع فيديو بعد";
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return "آخر فيديو: الآن";
        if (m < 60) return "آخر فيديو: منذ " + m + " دقيقة";
        long h = m / 60;
        if (h < 24) return "آخر فيديو: منذ " + h + (h <= 10 && h > 2 ? " ساعات" : " ساعة");
        long d = h / 24;
        if (d == 1) return "آخر فيديو: أمس";
        if (d == 2) return "آخر فيديو: منذ يومين";
        if (d < 11) return "آخر فيديو: منذ " + d + " أيام";
        return "آخر فيديو: منذ " + d + " يومًا";
    }

    static int alpha(int color, float a) { return Color.argb(Math.round(a * 255), Color.red(color), Color.green(color), Color.blue(color)); }
}
