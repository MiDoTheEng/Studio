package app.studio;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renews the quote library from Wikiquote (free, no key, Arabic and English): the pages of famous writers, where
 * quotes are listed under the books they come from. Runs only when you open the Quotes section and the last refresh
 * is a week old, or when you tap "renew" — never in the background.
 */
final class Wikiquote {
    /** {Arabic name, English name}: the English name finds the English page and the author's photos. */
    static final String[][] WRITERS = {
            {"فيودور دوستويفسكي", "Fyodor Dostoevsky"}, {"ليو تولستوي", "Leo Tolstoy"}, {"فرانز كافكا", "Franz Kafka"},
            {"ألبير كامو", "Albert Camus"}, {"إرنست همنغواي", "Ernest Hemingway"}, {"أوسكار وايلد", "Oscar Wilde"},
            {"غابرييل غارسيا ماركيز", "Gabriel García Márquez"}, {"كارلوس زافون", "Carlos Ruiz Zafón"},
            {"جورج أورويل", "George Orwell"}, {"فيكتور هوغو", "Victor Hugo"}, {"فريدريك نيتشه", "Friedrich Nietzsche"},
            {"هرمان هيسه", "Hermann Hesse"}, {"فرجينيا وولف", "Virginia Woolf"}, {"مارك توين", "Mark Twain"},
            {"تشارلز ديكنز", "Charles Dickens"}, {"جين أوستن", "Jane Austen"}, {"أنطوان دو سانت إكزوبيري", "Antoine de Saint-Exupéry"},
            {"راينر ماريا ريلكه", "Rainer Maria Rilke"}, {"ميلان كونديرا", "Milan Kundera"}, {"باولو كويلو", "Paulo Coelho"},
            {"جبران خليل جبران", "Kahlil Gibran"}, {"نجيب محفوظ", "Naguib Mahfouz"}, {"خورخي لويس بورخيس", "Jorge Luis Borges"},
            {"أنطون تشيخوف", "Anton Chekhov"}, {"سينيكا", "Seneca the Younger"}, {"ماركوس أوريليوس", "Marcus Aurelius"},
            {"فرناندو بيسوا", "Fernando Pessoa"}, {"وليم شكسبير", "William Shakespeare"}, {"طه حسين", "Taha Hussein"},
            {"مصطفى صادق الرافعي", "Mustafa Sadiq al-Rafi'i"}, {"عباس محمود العقاد", "Abbas el-Akkad"},
            {"غسان كنفاني", "Ghassan Kanafani"}, {"محمود درويش", "Mahmoud Darwish"}, {"إيليا أبو ماضي", "Elia Abu Madi"},
            // more writers, thinkers and poets (so the library keeps finding new quotes)
            {"ابن خلدون", "Ibn Khaldun"}, {"ابن رشد", "Averroes"}, {"ابن سينا", "Avicenna"}, {"جلال الدين الرومي", "Rumi"},
            {"المتنبي", "Al-Mutanabbi"}, {"أبو العلاء المعري", "Al-Ma'arri"}, {"علي الطنطاوي", "Ali al-Tantawi"},
            {"مصطفى لطفي المنفلوطي", "Mustafa Lutfi al-Manfaluti"}, {"توفيق الحكيم", "Tawfiq al-Hakim"},
            {"يوسف إدريس", "Yusuf Idris"}, {"أحمد شوقي", "Ahmed Shawqi"}, {"نزار قباني", "Nizar Qabbani"},
            {"أدونيس", "Adunis"}, {"ميخائيل نعيمة", "Mikhail Naimy"}, {"أمين معلوف", "Amin Maalouf"},
            {"عبد الرحمن منيف", "Abdul Rahman Munif"}, {"الطيب صالح", "Tayeb Salih"}, {"أحمد خالد توفيق", "Ahmed Khaled Tawfik"},
            {"مالك بن نبي", "Malek Bennabi"}, {"علي شريعتي", "Ali Shariati"}, {"زكي نجيب محمود", "Zaki Naguib Mahmoud"},
            {"مصطفى محمود", "Mostafa Mahmoud"}, {"أبو حامد الغزالي", "Al-Ghazali"}, {"ابن القيم", "Ibn Qayyim al-Jawziyya"},
            {"سقراط", "Socrates"}, {"أفلاطون", "Plato"}, {"أرسطو", "Aristotle"}, {"إبكتيتوس", "Epictetus"},
            {"كونفوشيوس", "Confucius"}, {"لاو تزو", "Laozi"}, {"آرثر شوبنهاور", "Arthur Schopenhauer"},
            {"سورين كيركغارد", "Søren Kierkegaard"}, {"جان بول سارتر", "Jean-Paul Sartre"}, {"إيمانويل كانط", "Immanuel Kant"},
            {"باروخ سبينوزا", "Baruch Spinoza"}, {"بليز باسكال", "Blaise Pascal"}, {"فولتير", "Voltaire"},
            {"جان جاك روسو", "Jean-Jacques Rousseau"}, {"ميشيل دي مونتين", "Michel de Montaigne"},
            {"رالف والدو إمرسون", "Ralph Waldo Emerson"}, {"هنري ديفيد ثورو", "Henry David Thoreau"},
            {"والت ويتمان", "Walt Whitman"}, {"إميلي ديكنسون", "Emily Dickinson"}, {"إدغار آلان بو", "Edgar Allan Poe"},
            {"فرانسيس بيكون", "Francis Bacon"}, {"جون ميلتون", "John Milton"}, {"وليام بليك", "William Blake"},
            {"جون كيتس", "John Keats"}, {"اللورد بايرون", "Lord Byron"}, {"تي إس إليوت", "T. S. Eliot"},
            {"سي إس لويس", "C. S. Lewis"}, {"جي آر آر تولكين", "J. R. R. Tolkien"}, {"ألدوس هكسلي", "Aldous Huxley"},
            {"جون شتاينبك", "John Steinbeck"}, {"ويليام فوكنر", "William Faulkner"}, {"ف. سكوت فيتزجيرالد", "F. Scott Fitzgerald"},
            {"كورت فونيغت", "Kurt Vonnegut"}, {"راي برادبري", "Ray Bradbury"}, {"توني موريسون", "Toni Morrison"},
            {"مايا أنجيلو", "Maya Angelou"}, {"سيلفيا بلاث", "Sylvia Plath"}, {"تشارلز بوكوفسكي", "Charles Bukowski"},
            {"جاك كيرواك", "Jack Kerouac"}, {"جورج برنارد شو", "George Bernard Shaw"}, {"ويليام بتلر ييتس", "W. B. Yeats"},
            {"جيمس جويس", "James Joyce"}, {"صامويل بيكيت", "Samuel Beckett"}, {"ألكسندر بوشكين", "Alexander Pushkin"},
            {"نيكولاي غوغول", "Nikolai Gogol"}, {"إيفان تورغينيف", "Ivan Turgenev"}, {"مكسيم غوركي", "Maxim Gorky"},
            {"بوريس باسترناك", "Boris Pasternak"}, {"ألكسندر سولجنيتسين", "Aleksandr Solzhenitsyn"},
            {"يوهان فولفغانغ فون غوته", "Johann Wolfgang von Goethe"}, {"فريدريش شيلر", "Friedrich Schiller"},
            {"توماس مان", "Thomas Mann"}, {"ستيفان زفايغ", "Stefan Zweig"}, {"ألبرت أينشتاين", "Albert Einstein"},
            {"مارسيل بروست", "Marcel Proust"}, {"أندريه جيد", "André Gide"}, {"سيمون دي بوفوار", "Simone de Beauvoir"},
            {"دانتي أليغييري", "Dante Alighieri"}, {"إيتالو كالفينو", "Italo Calvino"}, {"أومبرتو إيكو", "Umberto Eco"},
            {"ميغيل دي ثربانتس", "Miguel de Cervantes"}, {"بابلو نيرودا", "Pablo Neruda"}, {"أوكتافيو باث", "Octavio Paz"},
            {"إيزابيل الليندي", "Isabel Allende"}, {"خوسيه ساراماغو", "José Saramago"}, {"رابندراناث طاغور", "Rabindranath Tagore"},
            {"هاروكي موراكامي", "Haruki Murakami"}, {"ياسوناري كاواباتا", "Yasunari Kawabata"}, {"تشينوا أتشيبي", "Chinua Achebe"},
            {"أورهان باموق", "Orhan Pamuk"}, {"إليف شافاق", "Elif Shafak"}, {"ناظم حكمت", "Nâzım Hikmet"},
            {"فيكتور فرانكل", "Viktor Frankl"}, {"كارل يونغ", "Carl Jung"}, {"إريك فروم", "Erich Fromm"},
            {"برتراند راسل", "Bertrand Russell"}, {"وينستون تشرشل", "Winston Churchill"}, {"المهاتما غاندي", "Mahatma Gandhi"},
    };

    private static final long WEEK = 7L * 24 * 3600 * 1000;
    private static final int KEEP = 1500;         // per language
    private static final int PER_WRITER = 10;     // new quotes taken from one writer per refresh
    private static final int WANT = 24;           // a refresh stops once it has this many new quotes (per language)
    private static final int MAX_PAGES = 14;      // …or after this many writers' pages (keeps it quick)

    private Wikiquote() {}

    static boolean due(Context c) { return System.currentTimeMillis() - Prefs.p(c).getLong("wq_time", 0) > WEEK; }

    /** Writers you added yourself: {name as typed, English name or ""}. */
    static List<String[]> writers(Context c) {
        List<String[]> out = new ArrayList<>();
        for (String[] w : WRITERS) out.add(w);
        try {
            JSONArray a = new JSONArray(Prefs.s(c, "wq_mine", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONArray w = a.getJSONArray(i);
                out.add(new String[]{w.optString(0), w.optString(1)});
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void addWriter(Context c, String name) {
        try {
            JSONArray a = new JSONArray(Prefs.s(c, "wq_mine", "[]"));
            boolean ar = Photos.arabic(name);
            a.put(new JSONArray().put(ar ? name : "").put(ar ? "" : name));
            Prefs.put(c, "wq_mine", a.toString());
        } catch (Exception ignored) { }
    }

    /** Everything fetched so far for one language. */
    static List<QuoteSource.Quote> saved(Context c, String lang) {
        List<QuoteSource.Quote> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.s(c, "wq_" + lang, "[]"));
            for (int i = 0; i < a.length(); i++) {
                QuoteSource.Quote q = QuoteSource.Quote.from(a.getJSONObject(i));
                if (lang.equals("en") && !isEnglish(q.text)) continue;   // drops any non-English one saved earlier
                if (lang.equals("ar") && !Photos.arabic(q.text)) continue;
                out.add(q);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /**
     * Fetches a few writers per language (a different handful each time, so the library keeps growing). `only` = one
     * writer's name (just added) or null. Returns how many new quotes came in.
     */
    static int refresh(Context c, String only) {
        int added = 0;
        List<String[]> ws = new ArrayList<>();
        if (only != null) ws.add(Photos.arabic(only) ? new String[]{only, ""} : new String[]{"", only});
        else { ws.addAll(writers(c)); Collections.shuffle(ws); }
        List<String> recent = new ArrayList<>();
        for (String lang : new String[]{"ar", "en"}) {
            List<QuoteSource.Quote> have = saved(c, lang);
            HashSet<String> seen = new HashSet<>();
            for (QuoteSource.Quote q : have) seen.add(QuoteSource.norm(q.text));
            List<QuoteSource.Quote> fresh = new ArrayList<>();
            int pages = 0;
            for (String[] w : ws) {
                if (only == null && (fresh.size() >= WANT || pages >= MAX_PAGES)) break;
                String name = lang.equals("ar") ? w[0] : w[1];
                if (name.isEmpty()) continue;
                pages++;
                try {
                    // the WHOLE page, minus what's already in the library: a writer keeps giving new quotes
                    int took = 0;
                    for (QuoteSource.Quote q : fromPage(lang, name, w[1], w[0])) {
                        if (took >= (only != null ? 30 : PER_WRITER)) break;
                        if (seen.add(QuoteSource.norm(q.text))) { fresh.add(q); took++; }
                    }
                } catch (Exception ignored) { }
            }
            if (fresh.isEmpty()) continue;
            added += fresh.size();
            for (QuoteSource.Quote q : fresh) recent.add(QuoteSource.norm(q.text));
            JSONArray out = new JSONArray();
            for (QuoteSource.Quote q : fresh) out.put(q.json());
            for (QuoteSource.Quote q : have) { if (out.length() >= KEEP) break; out.put(q.json()); }
            Prefs.put(c, "wq_" + lang, out.toString());
        }
        if (!recent.isEmpty()) Prefs.put(c, "wq_recent", new JSONArray(recent).toString());
        if (only == null) Prefs.p(c).edit().putLong("wq_time", System.currentTimeMillis()).apply();
        QuoteSource.reload();
        return added;
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    /** The quotes on one writer's page (at most 12, short enough for a Short). */
    private static List<QuoteSource.Quote> fromPage(String lang, String name, String nameEn, String nameAr) throws Exception {
        String host = "https://" + lang + ".wikiquote.org/w/api.php?format=json&formatversion=2";
        JSONObject sr = new JSONObject(new String(Net.get(host + "&action=query&list=search&srlimit=1&srsearch=" + enc(name), 1_000_000),
                StandardCharsets.UTF_8));
        JSONArray hits = sr.optJSONObject("query") == null ? null : sr.getJSONObject("query").optJSONArray("search");
        if (hits == null || hits.length() == 0) return new ArrayList<>();
        String title = hits.getJSONObject(0).optString("title");
        if (!samePerson(title, name)) return new ArrayList<>();   // search gave another page: don't credit the wrong person
        JSONObject pr = new JSONObject(new String(Net.get(host + "&action=parse&prop=wikitext&redirects=1&page=" + enc(title), 3_000_000),
                StandardCharsets.UTF_8));
        String wt = pr.optJSONObject("parse") == null ? "" : pr.getJSONObject("parse").optString("wikitext");
        boolean ar = lang.equals("ar");
        String person = ar ? (nameAr.isEmpty() ? title : nameAr) : (nameEn.isEmpty() ? title : nameEn);
        List<QuoteSource.Quote> out = new ArrayList<>();
        String section = "", work = "";
        boolean skip = false;
        String[] lines = wt.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            Matcher h = HEAD.matcher(l);
            if (h.matches()) {
                int level = h.group(1).length();
                String t = clean(h.group(2));
                if (level <= 2) { section = t; work = ""; skip = BAD.matcher(t.toLowerCase(Locale.ROOT)).find(); }
                else work = t.replaceAll("\\s*\\(.*?\\)\\s*$", "").trim();
                if (level > 2 && BAD.matcher(t.toLowerCase(Locale.ROOT)).find()) skip = true;
                continue;
            }
            if (skip || !l.startsWith("*") || l.startsWith("**") || l.startsWith("*:")) continue;
            String q = clean(l.substring(1));
            // English pages put the original (Spanish, French, German…) first and the English translation under it
            boolean translated = false;
            if (!ar && !isEnglish(q) && i + 1 < lines.length && lines[i + 1].trim().startsWith("**")) {
                String tr = clean(lines[i + 1].trim().replaceFirst("^\\*+", ""));
                if (isEnglish(tr)) { q = tr; translated = true; }
            }
            int words = q.isEmpty() ? 0 : q.split("\\s+").length;
            if (words < 5 || words > 40) continue;
            if (ar != Photos.arabic(q)) continue;                    // the quote must be in this language
            if (!ar && !isEnglish(q)) continue;                      // English only, never the original language
            // a short "** source" line under the quote, else the book the section is about
            String src = work;
            if (!translated && i + 1 < lines.length && lines[i + 1].trim().startsWith("**")) {
                String s2 = clean(lines[i + 1].trim().replaceFirst("^\\*+", ""));
                if (!s2.isEmpty() && s2.length() < 90 && (ar == Photos.arabic(s2))) src = s2;
            }
            QuoteSource.Quote x = new QuoteSource.Quote();
            x.lang = lang;
            x.text = q;
            x.person = person;
            x.personEn = nameEn;
            x.source = src.length() > 80 ? "" : src;
            x.cat = QuoteSource.guessCat(q);
            x.writer = true;
            out.add(x);
        }
        Collections.shuffle(out);
        return out;
    }

    /** The page's title has the writer's name in it (any part of it longer than 2 letters). */
    private static boolean samePerson(String title, String name) {
        String t = QuoteSource.norm(title);
        for (String part : QuoteSource.norm(name).split("\\s+")) {
            if (part.length() > 2 && t.contains(part)) return true;
        }
        return false;
    }

    /** What the last refresh brought (shown first until you've seen them). */
    static HashSet<String> recent(Context c) {
        HashSet<String> out = new HashSet<>();
        try {
            JSONArray a = new JSONArray(Prefs.s(c, "wq_recent", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    private static final java.util.HashSet<String> EN = new java.util.HashSet<>(java.util.Arrays.asList(
            "the", "and", "is", "of", "to", "a", "you", "i", "that", "in", "it", "not", "we", "be", "are", "was", "my",
            "your", "what", "for", "with", "all", "but", "have", "they", "this", "one", "who", "our", "his", "her", "no", "so",
            "only", "when", "there", "can", "will", "than", "if", "do", "me", "he", "she", "at", "by", "from", "an", "as", "or"));
    private static final java.util.HashSet<String> FOREIGN = new java.util.HashSet<>(java.util.Arrays.asList(
            "el", "la", "los", "las", "que", "de", "y", "en", "un", "una", "es", "por", "con", "para", "del", "se", "lo", "su",
            "le", "les", "des", "et", "est", "une", "du", "qui", "pas", "dans", "ce", "il", "je", "vous", "nous", "sont",
            "der", "die", "das", "und", "ist", "nicht", "ich", "du", "ein", "eine", "zu", "mit", "sich", "auf", "den",
            "não", "uma", "com", "os", "as", "da", "do", "em", "di", "il", "che", "non", "per", "sono", "och", "att"));

    /** True when the text is English (and not Spanish, French, German, Portuguese, Italian…). */
    static boolean isEnglish(String s) {
        if (s == null || s.isEmpty()) return false;
        if (s.matches(".*[\\u0400-\\u04FF\\u0600-\\u06FF\\u0370-\\u03FF¿¡ñÑçÇãõœßäöüÄÖÜ].*")) return false;
        int en = 0, fo = 0, n = 0;
        for (String w : s.toLowerCase(Locale.ROOT).split("[^\\p{L}']+")) {
            if (w.isEmpty()) continue;
            n++;
            if (EN.contains(w)) en++;
            if (FOREIGN.contains(w)) fo++;
        }
        if (n == 0) return false;
        return en >= 1 && en > fo && (n < 6 || en * 8 >= n);
    }

    private static final Pattern HEAD = Pattern.compile("^(=+)\\s*(.*?)\\s*=+$");
    /** Sections that are not the writer's own words (disputed, misattributed, said about them, links). */
    private static final Pattern BAD = Pattern.compile(
            "disputed|misattribut|attributed|about |quotes about|external|see also|references|sources|cast|dialogue|"
          + "منسوب|مشكوك|عنه|عنها|قيل|أقوال عن|اقوال عن|وصلات|روابط|انظر|مراجع|مصادر");

    /** Wiki markup → plain text. */
    static String clean(String s) {
        s = s.replaceAll("(?s)<ref[^>]*/>", "").replaceAll("(?s)<ref.*?</ref>", "");
        s = s.replaceAll("(?s)\\{\\{[^{}]*\\}\\}", "").replaceAll("(?s)\\{\\{[^{}]*\\}\\}", "");
        s = s.replaceAll("\\[\\[(?:[^\\]|]*\\|)?([^\\]]*)\\]\\]", "$1");
        s = s.replaceAll("\\[https?://\\S+\\s+([^\\]]*)\\]", "$1").replaceAll("\\[https?://\\S+\\]", "");
        s = s.replaceAll("'{2,}", "").replaceAll("<[^>]+>", "").replace("&nbsp;", " ").replace("&quot;", "\"");
        s = s.replaceAll("\\s+", " ").trim();
        return QuoteSource.clean(s);
    }
}
