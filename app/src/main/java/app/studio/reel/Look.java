package app.studio.reel;

import android.content.Context;
import android.graphics.Color;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** The look of one video: a caption font and style, and a different background for each scene. Never repeats a recent look. */
final class Look {
    static final int NIGHT = 0, PARCH = 1, GEO = 2, BOKEH = 3, DUNES = 4, SILK = 5, RINGS = 6, GRID = 7, NSTYLES = 8, PHOTO = 8;
    static final int A_POP = 0, A_RISE = 1, NANIM = 2;

    // {top, bottom, accent, text}
    static final int[][][] PAL = {
        { // NIGHT
            {0xFF0A0F24, 0xFF1C2550, 0xFFE6C27A, 0xFFF3EDE0}, {0xFF060A12, 0xFF16263A, 0xFF9FD3E0, 0xFFEAF2F4},
            {0xFF0D0716, 0xFF2A1640, 0xFFE4B4D8, 0xFFF5ECF4}, {0xFF050505, 0xFF1E1A14, 0xFFD9B26A, 0xFFF0E8D8},
            {0xFF071A16, 0xFF0F3A33, 0xFFE0C98A, 0xFFEFF5EE}},
        { // PARCH: base, blotch, accent, ink
            {0xFFEFE2C6, 0xFFC9A877, 0xFF8A2E1E, 0xFF2A1C12}, {0xFFF2E9D8, 0xFFB89B72, 0xFF1F4E5A, 0xFF1E1A16},
            {0xFFE9D8B4, 0xFFA67C4E, 0xFF5A2A6E, 0xFF251A10}, {0xFFF4EBDD, 0xFFC2A98A, 0xFF2E5B34, 0xFF1C1A14},
            {0xFFE6D3AE, 0xFF9E7448, 0xFF7A1F2B, 0xFF22150C}},
        { // GEO
            {0xFF0E1A1A, 0xFF06302E, 0xFFD6B25E, 0xFFF2EBDD}, {0xFF14100C, 0xFF3A2414, 0xFFE0B36A, 0xFFF6EEE2},
            {0xFF0C1022, 0xFF14284A, 0xFF7FB2D9, 0xFFEDF2F8}, {0xFF1A0C10, 0xFF45162A, 0xFFE7B97A, 0xFFF7ECE6},
            {0xFF101010, 0xFF262626, 0xFFC9A45C, 0xFFEFEAE0}},
        { // BOKEH
            {0xFF120B07, 0xFF2D170C, 0xFFF0B060, 0xFFFBF1E4}, {0xFF070B14, 0xFF13203A, 0xFF8EC5FF, 0xFFEEF4FB},
            {0xFF100714, 0xFF2C1235, 0xFFF59AC0, 0xFFFBEFF5}, {0xFF06110C, 0xFF123326, 0xFFB8E0A0, 0xFFEFF7EC},
            {0xFF0F0F0F, 0xFF2B2420, 0xFFE8D2A0, 0xFFF6F1E8}},
        { // DUNES: sky top, horizon, sun, text
            {0xFF1B1035, 0xFFE38B5A, 0xFFFFD39A, 0xFFFFF6EA}, {0xFF0D1B33, 0xFFB86B6B, 0xFFFFC2A0, 0xFFFDF3EA},
            {0xFF2B1A12, 0xFFD9A066, 0xFFFFE2A8, 0xFFFFF8EC}, {0xFF0A0A1E, 0xFF5A3A6E, 0xFFF0C0FF, 0xFFF8F0FC},
            {0xFF14202B, 0xFFCF9F6A, 0xFFFFE6B0, 0xFFFFF9EE}},
        { // SILK
            {0xFF07070A, 0xFF15121C, 0xFFC8A2FF, 0xFFF3EFFA}, {0xFF060B0A, 0xFF0E211C, 0xFF7FE0C2, 0xFFEDF8F4},
            {0xFF0B0705, 0xFF241510, 0xFFFFB27A, 0xFFFBF2EA}, {0xFF05070C, 0xFF0E1628, 0xFF8AB4FF, 0xFFEEF3FF},
            {0xFF0A0606, 0xFF2A0E12, 0xFFFF8F8F, 0xFFFCEFEF}},
        { // RINGS
            {0xFF05101E, 0xFF0B2A4A, 0xFF3FD0FF, 0xFFEAF6FF}, {0xFF150606, 0xFF3A0F10, 0xFFFFB347, 0xFFFFF3E3},
            {0xFF06150E, 0xFF0C3A24, 0xFF9BF06B, 0xFFEEFAE8}, {0xFF100620, 0xFF2A0F4A, 0xFFFF6BD6, 0xFFFBEEFF},
            {0xFF050505, 0xFF1A1A1A, 0xFFFF5C4D, 0xFFF5F5F5}},
        { // GRID
            {0xFF070B14, 0xFF101A2E, 0xFF5CA8FF, 0xFFEFF4FC}, {0xFF0B0B0B, 0xFF1E1E22, 0xFFFFD24D, 0xFFFFF8E0},
            {0xFF0A1210, 0xFF14302A, 0xFF4DFFC3, 0xFFEAFBF5}, {0xFF14080A, 0xFF301018, 0xFFFF7A8A, 0xFFFFF0F2},
            {0xFF0C0A14, 0xFF1E1A34, 0xFFB69CFF, 0xFFF3F0FF}}
    };

    static final class Scene {
        int style, pal, particles;
        long seed;
        int top, bottom, accent, text;
        String photoPath;   // set when this scene uses a free-licence photo as its background
        boolean light() { return style == PARCH; }
    }

    String font;            // "a:File.ttf[:wght]" (asset) or "s:family[:bold]" (system)
    float fontScale = 1f;
    int anim;
    boolean pill;
    float captionY;
    long seed;
    final List<Scene> scenes = new ArrayList<>();

    private static int[] pool(String type) {
        switch (type) {
            case "history": return new int[]{PARCH, DUNES, NIGHT, SILK, GEO};
            case "news": return new int[]{RINGS, GRID, GEO, SILK, NIGHT};
            case "philosophy": return new int[]{PARCH, NIGHT, GEO, SILK, DUNES};
            case "quote": return new int[]{NIGHT, PARCH, GEO, DUNES, SILK, RINGS};
            case "football": return new int[]{BOKEH, GRID, RINGS, DUNES, SILK};
            default: return new int[]{NIGHT, PARCH, GEO, BOKEH, DUNES, SILK, RINGS, GRID};
        }
    }

    private static final String[] FONTS_AR = {
            "a:ElMessiri.ttf:700", "a:ReemKufi.ttf:700", "a:MarkaziText.ttf:700", "a:Amiri-Bold.ttf", "a:ScheherazadeNew-Bold.ttf"};
    private static final String[] FONTS_EN = {
            "a:ElMessiri.ttf:700", "a:ReemKufi.ttf:700", "s:sans-serif-black", "s:sans-serif-condensed:bold", "s:serif:bold"};

    static Look make(Context c, int nScenes, String type, boolean rtl) {
        Random r = new Random();
        int[] pool = pool(type);
        List<String> recent = new ArrayList<>(Arrays.asList(Prefs.s(c, Prefs.RECIPES, "").split(";")));
        Look best = null;
        String sig = "";
        for (int tries = 0; tries < 40; tries++) {
            Look l = new Look();
            String[] fonts = rtl ? FONTS_AR : FONTS_EN;
            l.font = fonts[r.nextInt(fonts.length)];
            l.fontScale = scale(l.font);
            l.anim = r.nextInt(NANIM);
            l.pill = r.nextInt(3) == 0;
            l.captionY = 0.57f + r.nextFloat() * 0.04f;
            l.seed = r.nextLong();
            int prev = -1;
            StringBuilder sb = new StringBuilder(l.font.hashCode() + "." + l.anim + l.pill);
            for (int i = 0; i < nScenes; i++) {
                Scene s = new Scene();
                int st;
                int guard = 0;
                do { st = pool[r.nextInt(pool.length)]; } while (st == prev && ++guard < 20);
                s.style = st;
                prev = st;
                s.pal = r.nextInt(PAL[st].length);
                s.particles = st == PARCH ? 0 : r.nextInt(3);
                s.seed = r.nextLong();
                float hue = (r.nextFloat() - 0.5f) * 16f;
                int[] p = PAL[st][s.pal];
                s.top = shift(p[0], hue);
                s.bottom = shift(p[1], hue);
                s.accent = shift(p[2], hue);
                s.text = p[3];
                l.scenes.add(s);
                sb.append('-').append(st).append(s.pal);
            }
            best = l;
            sig = sb.toString();
            if (!recent.contains(sig)) break;
        }
        recent.add(sig);
        while (recent.size() > 400) recent.remove(0);
        StringBuilder b = new StringBuilder();
        for (String s : recent) {
            if (s.isEmpty()) continue;
            if (b.length() > 0) b.append(';');
            b.append(s);
        }
        Prefs.put(c, Prefs.RECIPES, b.toString());
        return best;
    }

    static float scale(String f) {
        if (f.contains("MarkaziText")) return 1.12f;
        if (f.contains("ElMessiri") || f.contains("ReemKufi")) return 0.94f;
        if (f.contains("condensed")) return 1.08f;
        if (f.contains("black")) return 0.95f;
        return 1f;
    }

    static int shift(int c, float deg) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[0] = (hsv[0] + deg + 360f) % 360f;
        return Color.HSVToColor(Color.alpha(c), hsv);
    }
}
