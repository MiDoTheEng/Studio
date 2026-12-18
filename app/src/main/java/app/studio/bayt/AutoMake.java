package app.studio.bayt;

import android.content.Context;

/** Studio's auto mode: Bayt finds a poem (or continues the Quran where it stopped) and makes the Short, with no screens. */
public final class AutoMake {
    private AutoMake() {}

    /** kind: "poetry" or "quran". Returns {video uri, title, description}. */
    public static String[] make(Context c, String kind) throws Exception {
        Poem p;
        if (kind.equals("quran")) {
            String folder = Prefs.s(c, Prefs.Q_RECITER, Quran.RECITERS[0][0]);
            int[] pos = Quran.position(c, folder);
            int s = pos == null ? 1 : pos[0], a = pos == null ? 1 : pos[1];
            p = Quran.spec(s, a, a);
            p.reciter = folder;
            for (String e : Prefs.s(c, Prefs.Q_TR, "").split(",")) if (!e.isEmpty()) p.translations.add(e);
            p.quranTo = 0;   // decided by the 59-second limit, ending at a whole ayah
        } else {
            if (Prefs.s(c, Prefs.GEM_KEY).isEmpty()) throw new Exception("بيت محتاج مفتاح Gemini للشعر.");
            String th = Prefs.s(c, Prefs.P_THEME, Finder.THEMES[0]), er = Prefs.s(c, Prefs.P_ERA, Finder.ERAS[0]);
            String po = Prefs.s(c, Prefs.P_POET, Finder.POETS[0]);
            int n;
            try { n = Integer.parseInt(Prefs.s(c, Prefs.P_COUNT, "2")); } catch (Exception e) { n = 2; }
            p = Finder.find(c, th, er, po, n);
            Ai.prepare(c, p);
        }
        Generator.Result r = new Generator(c, p, (t, pg, pv) -> { }).run();
        return new String[]{r.uri.toString(), r.title, r.description};
    }
}
