package app.studio;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Where the quotes come from: a built-in library first (instant, free, every attribution checked by hand), and Gemini
 * (the Quotes key, the cheapest model, no thinking, no web search) only when you ask for new ones or for a topic the
 * library doesn't cover. Always 3 at a time.
 */
final class QuoteSource {
    static final class Quote {
        String text = "", person = "", personEn = "", source = "", lang = "ar", cat = "", title = "", theme = "";
        boolean writer;     // by a famous writer (built-in writers list or Wikiquote)
        List<String> tags = new ArrayList<>();

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                o.put("t", text).put("p", person).put("pe", personEn).put("s", source).put("l", lang).put("c", cat)
                        .put("ti", title).put("th", theme).put("tg", new JSONArray(tags)).put("w", writer);
            } catch (Exception ignored) { }
            return o;
        }

        static Quote from(JSONObject o) {
            Quote q = new Quote();
            q.text = o.optString("t"); q.person = o.optString("p"); q.personEn = o.optString("pe"); q.source = o.optString("s");
            q.lang = o.optString("l", "ar"); q.cat = o.optString("c"); q.title = o.optString("ti"); q.theme = o.optString("th");
            q.writer = o.optBoolean("w");
            JSONArray a = o.optJSONArray("tg");
            if (a != null) for (int i = 0; i < a.length(); i++) q.tags.add(a.optString(i));
            return q;
        }

        /** The name used to look the person up: English when known, else as written. */
        String searchName() { return personEn.isEmpty() ? person : personEn; }
    }

    static final String[] CATS = {"writers", "", "love", "philosophy", "wisdom", "motivation", "pride", "life", "pain", "friendship", "solitude"};
    static final String[] CAT_AR = {"أدباء مشهورين", "الكل", "حب", "فلسفة", "حكمة", "تحفيز", "فخر وكرامة", "حياة", "ألم وحزن", "صداقة", "وحدة"};
    private static final String[] CAT_EN_WORDS = {"", "", "love", "philosophy", "wisdom", "motivation and perseverance", "pride, dignity and self-respect",
            "life", "pain, sadness and suffering", "friendship", "solitude and being alone"};

    /** Arabic library tags → category. */
    private static final Map<String, String> AR_TAG = new HashMap<>();
    static {
        for (String t : new String[]{"حب", "غزل", "فراق", "وفاء"}) AR_TAG.put(t, "love");
        for (String t : new String[]{"فلسفة", "عقل", "نفس", "حرية"}) AR_TAG.put(t, "philosophy");
        for (String t : new String[]{"حكمة", "نصيحة", "أخلاق", "كلام", "علم", "تواضع", "عدل"}) AR_TAG.put(t, "wisdom");
        for (String t : new String[]{"همة", "طموح", "إرادة", "عمل", "أمل", "تفاؤل", "فرصة"}) AR_TAG.put(t, "motivation");
        for (String t : new String[]{"فخر", "اعتماد على النفس", "ثقة", "كرم"}) AR_TAG.put(t, "pride");
        for (String t : new String[]{"حياة", "زمن", "دنيا", "عمر", "وقت", "قدر"}) AR_TAG.put(t, "life");
        for (String t : new String[]{"صبر", "ظلم", "فرج", "ذكرى"}) AR_TAG.put(t, "pain");
        for (String t : new String[]{"أهل", "مجتمع"}) AR_TAG.put(t, "friendship");
        for (String t : new String[]{"صمت", "زهد"}) AR_TAG.put(t, "solitude");
    }

    private static List<Quote> ar, en;

    private QuoteSource() {}

    private static synchronized List<Quote> library(Context c, String lang) {
        if (lang.equals("ar") && ar != null) return ar;
        if (lang.equals("en") && en != null) return en;
        List<Quote> out = new ArrayList<>();
        try (java.io.InputStream in = c.getAssets().open(lang.equals("ar") ? "quotes_ar.json" : "quotes_en.json")) {
            JSONArray a = new JSONArray(new String(Net.readAll(in), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Quote q = new Quote();
                q.lang = lang;
                q.text = o.optString("q");
                q.person = o.optString("p");
                q.source = o.optString("src");
                if (lang.equals("en")) {
                    q.personEn = q.person;
                    q.cat = o.optString("cat");
                } else {
                    q.personEn = o.optString("pq");
                    q.theme = o.optString("th");
                    JSONArray t = o.optJSONArray("tags");
                    if (t != null) for (int k = 0; k < t.length(); k++) {
                        String tag = t.optString(k);
                        q.tags.add(tag.replace(' ', '_'));
                        if (q.cat.isEmpty() && AR_TAG.containsKey(tag)) q.cat = AR_TAG.get(tag);
                    }
                }
                out.add(q);
            }
        } catch (Exception ignored) { }
        // famous writers: the built-in list, then everything Wikiquote has brought in
        try (java.io.InputStream in = c.getAssets().open("quotes_writers.json")) {
            JSONArray a = new JSONArray(new String(Net.readAll(in), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (!o.optString("l").equals(lang)) continue;
                Quote q = new Quote();
                q.lang = lang;
                q.text = o.optString("q");
                q.person = o.optString("p");
                q.personEn = o.optString("pe");
                q.source = o.optString("src");
                q.cat = o.optString("cat");
                q.writer = true;
                out.add(q);
            }
        } catch (Exception ignored) { }
        out.addAll(Wikiquote.saved(c, lang));
        if (lang.equals("ar")) ar = out; else en = out;
        return out;
    }

    /** Forget the loaded library (after Wikiquote brought new quotes). */
    static synchronized void reload() { ar = null; en = null; }

    /** A rough theme from the words, for quotes that come without one. */
    static String guessCat(String text) {
        String t = norm(text);
        String[][] k = {
            {"love", "حب", "قلب", "عشق", "هوي", "love", "heart", "beloved"},
            {"pain", "الم", "حزن", "وجع", "دموع", "معانا", "pain", "suffer", "sorrow", "tears", "grief"},
            {"solitude", "وحد", "عزل", "صمت", "alone", "solitude", "lonel", "silence"},
            {"friendship", "صديق", "صداق", "رفيق", "friend"},
            {"pride", "كرام", "كبرياء", "فخر", "عزه", "dignity", "pride", "honou", "courage"},
            {"motivation", "امل", "حلم", "اراد", "نجاح", "hope", "dream", "will", "succe", "strength"},
            {"philosophy", "حقيق", "وجود", "حري", "عقل", "معني", "truth", "exist", "freedom", "reason", "meaning", "god"},
            {"life", "حيا", "عمر", "زمن", "life", "live", "time", "death"},
        };
        for (String[] row : k) for (int i = 1; i < row.length; i++) if (t.contains(row[i])) return row[0];
        return "wisdom";
    }

    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[\\u064B-\\u0652\\u0670\\u0640]", "").replaceAll("[إأآ]", "ا")
                .replace('ى', 'ي').replace('ة', 'ه').trim();
    }

    /** Up to 3 library quotes for this category / words that are not in `seen`, in a fresh random order every time. */
    static List<Quote> fromLibrary(Context c, String lang, String cat, String words, HashSet<String> seen) {
        List<Quote> pool = new ArrayList<>();
        String w = norm(words == null ? "" : words);
        for (Quote q : library(c, lang)) {
            if (seen.contains(norm(q.text))) continue;
            if (cat.equals("writers") ? !q.writer : !cat.isEmpty() && !cat.equals(q.cat)) continue;
            if (!w.isEmpty() && !(norm(q.person).contains(w) || norm(q.text).contains(w) || norm(q.personEn).contains(w)
                    || norm(String.join(" ", q.tags)).contains(w))) continue;
            pool.add(q);
        }
        Collections.shuffle(pool);
        // the newest from the last library refresh come first
        HashSet<String> recent = Wikiquote.recent(c);
        if (!recent.isEmpty()) {
            List<Quote> first = new ArrayList<>(), rest = new ArrayList<>();
            for (Quote q : pool) (recent.contains(norm(q.text)) ? first : rest).add(q);
            first.addAll(rest);
            pool = first;
        }
        return pool.size() > 3 ? new ArrayList<>(pool.subList(0, 3)) : pool;
    }

    /** 3 new quotes from Gemini. */
    static List<Quote> fromGemini(Context c, String lang, String cat, String words, HashSet<String> seen) throws Exception {
        boolean arb = lang.equals("ar");
        String L = arb ? "Arabic" : "English";
        int ci = 0;
        for (int i = 0; i < CATS.length; i++) if (CATS[i].equals(cat)) ci = i;
        StringBuilder pr = new StringBuilder();
        pr.append("You help the creator of a YouTube Shorts channel of famous quotes. Give exactly 3 quotes in ").append(L).append(".\n");
        if (words != null && !words.trim().isEmpty())
            pr.append("Topic or person: ").append(words.trim()).append(". If it is a person, all 3 quotes are by that person.\n");
        else if (cat.equals("writers"))
            pr.append("From famous novelists and writers of world literature (Dostoevsky, Tolstoy, Kafka, Camus, Hemingway, Zafon, Marquez, Hugo, ")
              .append("Wilde, Orwell, Hesse, Gibran, Naguib Mahfouz, Taha Hussein, Mustafa Sadiq al-Rafi'i and the like), from their books, three different writers.\n");
        else if (ci > 1) pr.append("Theme: ").append(CAT_EN_WORDS[ci]).append(".\n");
        else pr.append("Any theme; three different famous people.\n");
        pr.append("Mix famous writers, novelists, philosophers, poets, scientists and historical figures from every culture")
          .append(arb ? " (world authors in a faithful, well-known Arabic translation are welcome, like Dostoevsky, Camus, Seneca, as well as Arab authors)" : "")
          .append(". Only quotes you are certain this person really said or wrote, preferably with a known book or speech; never the commonly misattributed internet quotes. ")
          .append("Each quote 6 to 35 words, deep and striking, not a cliche. No hate, no sexual content, no politics, no religion debates.\n");
        if (!seen.isEmpty()) {
            pr.append("Do not repeat any of these:\n");
            int n = 0;
            for (String s : seen) { if (n++ >= 30) break; pr.append("- ").append(s).append('\n'); }
        }
        pr.append("Return JSON {\"quotes\":[{\"quote\",\"person\",\"person_en\",\"source\",\"title\",\"hashtags\",\"photo_mood\"}]}: ")
          .append("quote and person in ").append(L).append("; person_en = the person's usual English name (for finding their portrait); ")
          .append("source = book, play, letter or speech in ").append(L).append(", or \"\"; title = a YouTube Shorts title in ").append(L)
          .append(" up to 70 characters: a short hook with the person's name that does NOT repeat the quote; hashtags = 3 to 5 words without #; photo_mood = 2 to 4 English words for a matching moody photo (no people).");

        JSONObject body = new JSONObject()
            .put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", pr.toString())))))
            .put("generationConfig", new JSONObject().put("temperature", 0.9).put("maxOutputTokens", 2048)
                .put("responseMimeType", "application/json")
                .put("thinkingConfig", new JSONObject().put("thinkingBudget", 0)));
        String t = Gemini.call(c, "quotes", body);
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) throw new Exception("Gemini رجّع رد مش مفهوم، جرّب تاني.");
        JSONArray arr = new JSONObject(t.substring(a, b + 1)).optJSONArray("quotes");
        List<Quote> out = new ArrayList<>();
        if (arr != null) for (int i = 0; i < arr.length() && out.size() < 3; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Quote q = new Quote();
            q.lang = lang;
            q.cat = cat.equals("writers") ? "" : cat;
            q.writer = cat.equals("writers");
            q.text = clean(o.optString("quote"));
            q.person = clean(o.optString("person"));
            if (q.text.isEmpty() || q.person.isEmpty() || seen.contains(norm(q.text))) continue;
            q.personEn = clean(o.optString("person_en"));
            q.source = clean(o.optString("source"));
            q.title = clean(o.optString("title"));
            q.theme = clean(o.optString("photo_mood"));
            JSONArray h = o.optJSONArray("hashtags");
            if (h != null) for (int k = 0; k < h.length() && q.tags.size() < 5; k++) {
                String x = h.optString(k).replace("#", "").trim().replaceAll("\\s+", "_");
                if (!x.isEmpty()) q.tags.add(x);
            }
            out.add(q);
        }
        if (out.isEmpty()) throw new Exception("مفيش اقتباسات جديدة دلوقتي، جرّب كلمة تانية.");
        return out;
    }

    static String clean(String s) {
        if (s == null) return "";
        s = s.trim();
        while (s.length() > 1 && "\"'«»“”".indexOf(s.charAt(0)) >= 0 && "\"'«»“”".indexOf(s.charAt(s.length() - 1)) >= 0)
            s = s.substring(1, s.length() - 1).trim();
        return s;
    }

    /**
     * YouTube title and description, made on the phone (no tokens). The title is a short hook with the writer's name and
     * never repeats the quote; the description carries the quote itself, where it comes from, a line for the comments
     * and the hashtags.
     */
    static String title(Quote q) {
        if (!q.title.isEmpty() && !sameText(q.title, q.text)) return q.title;
        boolean ar = q.lang.equals("ar");
        String p = q.person.isEmpty() ? (ar ? "كاتب عظيم" : "a great writer") : q.person;
        String c = q.cat.isEmpty() ? guessCat(q.text) : q.cat;
        String[] t;
        if (ar) switch (c) {
            case "love": t = new String[]{"أصدق ما قاله " + p + " عن الحب", p + " يكتب عن الحب.. اسمعها للآخر", "كلمة من " + p + " لكل قلب"}; break;
            case "pain": t = new String[]{p + " عن الألم.. كلام بيوجع", "جملة من " + p + " هتحس إنها مكتوبة ليك", p + " فهم الوجع أكتر من أي حد"}; break;
            case "solitude": t = new String[]{p + " عن الوحدة", "لو حاسس إنك لوحدك.. اسمع " + p, "عزلة " + p + " في سطر واحد"}; break;
            case "friendship": t = new String[]{p + " عن الصداقة الحقيقية", "ابعتها لصاحبك.. " + p}; break;
            case "pride": t = new String[]{p + " عن الكرامة", "درس في الكبرياء من " + p}; break;
            case "motivation": t = new String[]{"كلمات " + p + " اللي هتقوّمك من مكانك", p + " يقولك متستسلمش"}; break;
            case "philosophy": t = new String[]{"فلسفة " + p + " في جملة واحدة", "فكرة من " + p + " هتخليك تفكر"}; break;
            case "life": t = new String[]{p + " يلخّص الحياة في سطر", "درس في الحياة من " + p}; break;
            default: t = new String[]{"حكمة من " + p + " تستاهل تقف عندها", "جملة واحدة من " + p + " تكفي"};
        } else switch (c) {
            case "love": t = new String[]{"The truest thing " + p + " wrote about love", p + " on love"}; break;
            case "pain": t = new String[]{p + " on pain", "Words from " + p + " for anyone who is hurting"}; break;
            case "solitude": t = new String[]{p + " on being alone", "If you feel alone, listen to " + p}; break;
            case "friendship": t = new String[]{p + " on true friendship", "Send this to a friend | " + p}; break;
            case "pride": t = new String[]{p + " on dignity", "A lesson in self-respect from " + p}; break;
            case "motivation": t = new String[]{p + " will make you keep going", "Don't give up | " + p}; break;
            case "philosophy": t = new String[]{p + "'s philosophy in one sentence", "A thought from " + p + " that stays with you"}; break;
            case "life": t = new String[]{p + " sums up life in one line", "A life lesson from " + p}; break;
            default: t = new String[]{"Wisdom from " + p + " worth stopping for", "One sentence from " + p};
        }
        String out = t[Math.abs(q.text.hashCode()) % t.length];
        if (!q.source.isEmpty() && out.length() + q.source.length() < 85)
            out += ar ? " | «" + q.source + "»" : " | " + q.source;
        return out;
    }

    static String description(Quote q) {
        boolean ar = q.lang.equals("ar");
        StringBuilder d = new StringBuilder();
        d.append(ar ? "«" + q.text + "»" : "\u201C" + q.text + "\u201D");
        if (!q.person.isEmpty()) {
            d.append("\n\u2014 ").append(q.person);
            if (!q.source.isEmpty()) d.append(ar ? "، من «" + q.source + "»" : ", " + q.source);
        }
        d.append("\n\n").append(ar ? "إيه أكتر جملة فضلت في دماغك من كلام " + (q.person.isEmpty() ? "الكتّاب" : q.person)
                + "؟ اكتبها في التعليقات، وتابع القناة لاقتباسات من أعظم الكتّاب كل يوم."
                : "Which line stayed with you? Tell me in the comments, and follow for words from the greatest writers every day.");
        d.append("\n\n");
        List<String> tags = new ArrayList<>(q.tags);
        if (!q.person.isEmpty()) tags.add(q.person.replace(' ', '_'));
        if (ar) { tags.add("اقتباسات"); tags.add("أدب"); } else { tags.add("quotes"); tags.add("literature"); }
        tags.add("shorts");
        HashSet<String> seenTags = new HashSet<>();
        for (String t : tags) if (seenTags.add(t)) d.append('#').append(t.replace(' ', '_')).append(' ');
        return d.toString().trim();
    }

    /** True when a title just repeats the quote. */
    private static boolean sameText(String title, String quote) {
        String a = norm(title), b = norm(quote);
        if (b.length() < 12) return a.contains(b);
        return a.contains(b.substring(0, Math.min(b.length(), 25)));
    }
}
