package app.studio;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The same top of the screen in every section: "السجل" and "الإعدادات" in the same place, and the same three steps
 * (choose → review & design → the video) with the current one lit, so every section is used the same way.
 */
public final class Steps {
    public static final String[] NAMES = {"اختار", "راجع وصمّم", "الفيديو"};

    private Steps() {}

    /** step: 1..3 lights that step, 0 shows no steps (history, settings). history / settings may be null. */
    public static View top(Context c, int step, Runnable history, Runnable settings) {
        LinearLayout col = Ui.col(c);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout actions = Ui.row(c);
        if (history != null) actions.addView(Ui.chip(c, "⏲  السجل", false, v -> history.run()));
        if (settings != null) actions.addView(Ui.chip(c, "⚙  الإعدادات", false, v -> settings.run()));
        if (actions.getChildCount() > 0) col.addView(actions);

        if (step > 0) {
            LinearLayout bar = Ui.row(c);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            for (int i = 0; i < NAMES.length; i++) {
                boolean on = i + 1 == step, done = i + 1 < step;
                TextView n = Ui.text(c, String.valueOf(i + 1), 12, on ? 0xFF16110A : (done ? Ui.GOLD : Ui.MUTE), true);
                n.setGravity(Gravity.CENTER);
                n.setBackground(on ? Ui.round(c, Ui.GOLD, 50) : Ui.roundStroke(c, Ui.BG, done ? Ui.GOLD : Ui.LINE, 50));
                int d = Ui.dp(c, 24);
                bar.addView(n, new LinearLayout.LayoutParams(d, d));
                TextView t = Ui.text(c, NAMES[i], 13, on ? Ui.TXT : Ui.MUTE, on);
                t.setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 6), 0);
                bar.addView(t);
                if (i < NAMES.length - 1) {
                    View line = new View(c);
                    line.setBackgroundColor(done ? Ui.GOLD : Ui.LINE);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(c, 1.5f), 1);
                    lp.setMarginEnd(Ui.dp(c, 6));
                    bar.addView(line, lp);
                }
            }
            col.addView(bar);
            Ui.margins(c, bar, 0, 12, 0, 4);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(c, 12);
        col.setLayoutParams(lp);
        return col;
    }
}
