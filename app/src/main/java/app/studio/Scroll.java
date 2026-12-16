package app.studio;

import android.view.ViewTreeObserver;
import android.widget.ScrollView;

import java.util.HashMap;

/**
 * No screen ever jumps back to the top because you did something. Every screen remembers where you were: when it is
 * redrawn (a choice, a new photo, a refresh) or you come back to it, it opens exactly there. Only a screen you have
 * never opened starts at the top.
 */
public final class Scroll {
    private static final HashMap<String, Integer> POS = new HashMap<>();

    private Scroll() {}

    /** Call right after creating a screen's ScrollView. `key` names the screen (section + screen name). */
    public static void keep(ScrollView sv, String key) {
        final Integer saved = POS.get(key);
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> POS.put(key, y));
        if (saved == null || saved <= 0) return;
        sv.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            int tries = 0;
            @Override public void onGlobalLayout() {
                if (sv.getChildAt(0) == null || sv.getChildAt(0).getHeight() <= 0) return;
                sv.scrollTo(0, saved);
                POS.put(key, saved);
                // content can still grow (pictures, lists filled a moment later): hold the place a few more layouts
                if (++tries >= 4 || sv.getScrollY() == saved) sv.getViewTreeObserver().removeOnGlobalLayoutListener(this);
            }
        });
    }
}
