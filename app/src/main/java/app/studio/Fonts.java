package app.studio;

import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * One calm font for the screens of every section (Cairo, as on the first screen). Only the app's own text is changed:
 * text drawn in a chosen font on purpose (a poem preview, the font samples) keeps its font, and the videos are not touched.
 */
public final class Fonts {
    private Fonts() {}

    /** Watches a section's screen and gives every new label, button and box the Studio font. */
    public static void follow(View root) {
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> apply(root));
        apply(root);
    }

    public static void apply(View v) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            Typeface cur = t.getTypeface();
            if (isSystem(cur)) {
                boolean bold = cur != null && (cur.isBold() || (cur.getStyle() & Typeface.BOLD) != 0);
                Typeface want = Ui.font(v.getContext(), bold);
                if (cur != want) t.setTypeface(want);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) apply(g.getChildAt(i));
        }
    }

    /** The phone's own fonts (what a screen gets when nobody chose a font). */
    private static boolean isSystem(Typeface t) {
        if (t == null) return true;
        return t.equals(Typeface.DEFAULT) || t.equals(Typeface.DEFAULT_BOLD) || t.equals(Typeface.SANS_SERIF)
                || t.equals(Typeface.SERIF) || t.equals(Typeface.MONOSPACE)
                || t.equals(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
                || t.equals(Typeface.create(Typeface.SERIF, Typeface.BOLD))
                || t.equals(Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
                || t.equals(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
    }
}
