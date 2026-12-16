package app.studio.reel;

import java.util.ArrayList;
import java.util.List;

/** When each scene is spoken, and when each caption phrase appears. */
final class Timeline {
    static final class Phrase {
        String text;
        double start, end;       // speech times
        double showStart, showEnd;
    }

    static final class Seg {
        int index;
        double start, end;       // speech times of the whole scene
        double sceneStart, sceneEnd;   // the scene's slot on screen (background changes at sceneStart)
        final List<Phrase> phrases = new ArrayList<>();
    }

    final List<Seg> segs = new ArrayList<>();
    double total;

    /** Fixes the on-screen slots: a scene lasts from the middle of the pause before it to the middle of the pause after it. */
    void finish(double total) {
        this.total = total;
        for (int i = 0; i < segs.size(); i++) {
            Seg s = segs.get(i);
            s.sceneStart = i == 0 ? 0 : (segs.get(i - 1).end + s.start) / 2;
            s.sceneEnd = i + 1 < segs.size() ? (s.end + segs.get(i + 1).start) / 2 : total;
            for (int k = 0; k < s.phrases.size(); k++) {
                Phrase p = s.phrases.get(k);
                p.showStart = k == 0 ? Math.max(0, p.start - 0.12) : p.start - 0.05;
                p.showEnd = k + 1 < s.phrases.size() ? s.phrases.get(k + 1).start - 0.05 : s.end + 0.3;
            }
        }
    }

    int sceneAt(double t) {
        int idx = 0;
        for (int i = 0; i < segs.size(); i++) if (t >= segs.get(i).sceneStart) idx = i;
        return idx;
    }
}
