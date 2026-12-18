package app.studio.kora;

import android.content.Context;

/** Studio's auto mode: Kora picks a current topic itself (stats or quiz) and makes the Short, with no screens. */
public final class AutoMake {
    private AutoMake() {}

    /** section: "stats" or "quiz". Returns {video uri, title, description}. */
    public static String[] make(Context c, String section) throws Exception {
        if (Prefs.s(c, Prefs.GEM_KEY).isEmpty()) throw new Exception("كورة محتاجة مفتاح Gemini.");
        String qt = Prefs.s(c, Prefs.QUIZ_TYPE);
        Ai.Answer a = section.equals("quiz") ? Ai.quiz(c, qt, "") : Ai.stats(c, "");
        Script s = Script.build(section, qt, "", a);
        Producer.Result r = new Producer(c, s, (t, p, pv) -> { }).run();
        return new String[]{r.uri.toString(), r.title, r.description};
    }
}
