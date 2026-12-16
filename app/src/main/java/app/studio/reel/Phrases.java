package app.studio.reel;

import java.util.ArrayList;
import java.util.List;

/** Splits a scene's narration into short caption phrases (2 to 6 words), the way short-form captions are read. */
final class Phrases {
    private Phrases() {}

    static List<String> split(String text) {
        String t = text.trim().replaceAll("\\s+", " ");
        List<String> parts = new ArrayList<>();
        for (String s : t.split("(?<=[.!?؟،,;:؛…])\\s+")) if (!s.trim().isEmpty()) parts.add(s.trim());
        if (parts.isEmpty()) parts.add(t);

        List<String> chunks = new ArrayList<>();
        for (String s : parts) {
            String[] w = s.split(" ");
            if (w.length <= 6) { chunks.add(s); continue; }
            int k = (int) Math.ceil(w.length / 5.0);
            int per = (int) Math.ceil((double) w.length / k);
            for (int i = 0; i < w.length; i += per) chunks.add(join(w, i, Math.min(w.length, i + per)));
        }

        List<String> out = new ArrayList<>();
        for (String s : chunks) {
            if (words(s) < 2 && !out.isEmpty()) out.set(out.size() - 1, out.get(out.size() - 1) + " " + s);
            else out.add(s);
        }
        if (out.size() > 1 && words(out.get(0)) < 2) {
            out.set(1, out.get(0) + " " + out.get(1));
            out.remove(0);
        }

        List<String> shown = new ArrayList<>();
        for (String s : out) {
            String x = s.replaceAll("[,;:،؛.]+$", "").trim();
            shown.add(x.isEmpty() ? s : x);
        }
        return shown;
    }

    private static int words(String s) { return s.trim().split(" ").length; }

    private static String join(String[] w, int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < to; i++) { if (i > from) b.append(' '); b.append(w[i]); }
        return b.toString();
    }
}
