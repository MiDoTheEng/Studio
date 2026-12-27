package app.studio.reel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public class MainActivity extends Activity {
    static final int BG = 0xFF0D0F14, CARD = 0xFF171A21, FIELD = 0xFF1F232C, ACC = 0xFFFF5C4D,
            TXT = 0xFFEEF0F4, MUTE = 0xFF8A93A3, RED = 0xFFFF6B6B, GREEN = 0xFF7FD99A, AMBER = 0xFFFFC857;

    static final String[] TYPE_CODES = {"auto", "history", "news", "football", "facts", "story", "philosophy"};
    static final String[] TYPE_NAMES = {"Auto", "History", "News", "Football", "Facts", "Explainer", "Philosophy"};
    static final String[] LEN_CODES = {"short", "normal", "long"};
    static final String[] LEN_NAMES = {"Short (~30 s)", "Normal (~45 s)", "Long (~60 s)"};

    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private Project project;
    private Generator gen;
    private AudioTrack player;
    private String screen = "compose";

    // map videos: recording your own voice
    private static final int REQ_MIC = 77;
    private VoiceRec rec;
    private Project.Scene recScene;
    private Runnable recTick;

    // review fields
    private final List<EditText[]> sceneFields = new ArrayList<>();
    private EditText titleF, descF, tagsF, labelF;
    private final HashMap<String, Bitmap> thumbs = new HashMap<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                    in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        setContentView(root);
        app.studio.Fonts.follow(root);   // the same calm font as the rest of Studio
        takeShared(getIntent());
        showCompose();
        ex.submit(() -> VoiceRec.clean(this));
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (takeShared(i) && gen == null) showCompose();
    }

    private boolean takeShared(Intent i) {
        if (i != null && Intent.ACTION_SEND.equals(i.getAction())) {
            String t = i.getStringExtra(Intent.EXTRA_TEXT);
            if (t != null && !t.trim().isEmpty()) {
                Prefs.put(this, Prefs.DRAFT, t);
                Prefs.put(this, Prefs.LANG, hasArabic(t) ? "ar" : "en");
                return true;
            }
        }
        return false;
    }

    private static boolean hasArabic(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= 0x0621 && ch <= 0x064A) return true;
        }
        return false;
    }

    @Override
    public void onBackPressed() {
        if (screen.equals("progress")) return;
        if (screen.equals("compose")) super.onBackPressed();
        else if (screen.equals("result-history")) showLibrary();
        else if (screen.equals("qreview")) showQuotes();
        else showCompose();
    }

    @Override
    protected void onResume() {
        super.onResume();
        app.studio.LayoutEditor.attach(this);   // so the place-things screen can open over this section
    }

    @Override
    protected void onPause() {
        super.onPause();
        app.studio.LayoutEditor.detach(this);
        stopRec(false);   // leaving the screen ends the recording and keeps it
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) player.release();
        ex.shutdownNow();
        mapRun++;
        mapEx.shutdownNow();
    }

    // ================================================================== screens

    private void showCompose() {
        screen = "compose";
        final String lang = Prefs.s(this, Prefs.LANG);
        final boolean ar = lang.equals("ar");
        LinearLayout col = page("Reel", true);
        col.addView(label("Type an event or a title. Reel looks it up, writes the script and makes a vertical Short "
                + "with the text on screen, starting straight with the story.", 14, MUTE));
        gap(col, 10);
        col.addView(engineLine());
        gap(col, 14);

        col.addView(label("Language of the video", 13, MUTE));
        LinearLayout lr = row();
        lr.addView(weight(choice("العربية", ar, v -> setLang("ar"))));
        gapH(lr, 10);
        lr.addView(weight(choice("English", !ar, v -> setLang("en"))));
        col.addView(lr);
        gap(col, 12);

        final boolean map = Prefs.s(this, Prefs.STYLE).equals("map");
        final EditText topicF = field(ar ? "اكتب الحدث أو العنوان…" : "Type the event or title…", ar, 4);
        topicF.setText(Prefs.s(this, Prefs.DRAFT, ""));
        col.addView(label("Look of the video", 13, MUTE));
        LinearLayout sr = row();
        sr.addView(weight(choice("🗺 Map", map, v -> { Prefs.put(this, Prefs.DRAFT, topicF.getText().toString().trim()); Prefs.put(this, Prefs.STYLE, "map"); showCompose(); })));
        gapH(sr, 10);
        sr.addView(weight(choice("🖼 Photos", !map, v -> { Prefs.put(this, Prefs.DRAFT, topicF.getText().toString().trim()); Prefs.put(this, Prefs.STYLE, ""); showCompose(); })));
        col.addView(sr);
        if (map) {
            gap(col, 6);
            col.addView(label("A satellite map that flies from place to place, countries that light up, routes and numbers. "
                    + "Best for borders, wars, trade, travel, islands and “why is this place like that” stories.", 12, MUTE));
        }
        gap(col, 12);

        LinearLayout opts = row();
        LinearLayout c1 = new LinearLayout(this);
        c1.setOrientation(LinearLayout.VERTICAL);
        c1.addView(label("Type", 13, MUTE));
        Spinner typeS = spinner(TYPE_NAMES, TYPE_NAMES[Math.max(0, Arrays.asList(TYPE_CODES).indexOf(Prefs.s(this, Prefs.TYPE)))]);
        c1.addView(typeS);
        LinearLayout c2 = new LinearLayout(this);
        c2.setOrientation(LinearLayout.VERTICAL);
        c2.addView(label("Length", 13, MUTE));
        Spinner lenS = spinner(LEN_NAMES, LEN_NAMES[Math.max(0, Arrays.asList(LEN_CODES).indexOf(Prefs.s(this, Prefs.LENGTH)))]);
        c2.addView(lenS);
        opts.addView(weight(c1));
        gapH(opts, 10);
        opts.addView(weight(c2));
        col.addView(opts);
        gap(col, 12);

        col.addView(topicF);
        gap(col, 8);
        CheckBox photosC = new CheckBox(this);
        photosC.setText("Add free-licence photos when found (credits go in the description)");
        photosC.setTextColor(TXT);
        photosC.setChecked(Prefs.s(this, Prefs.PHOTOS).equals("1"));
        photosC.setOnCheckedChangeListener((b, on) -> Prefs.put(this, Prefs.PHOTOS, on ? "1" : "0"));
        if (!map) col.addView(photosC);
        gap(col, 12);

        col.addView(btn("Ideas — what people care about now", false, v -> {
            Prefs.put(this, Prefs.DRAFT, topicF.getText().toString().trim());
            Prefs.put(this, Prefs.TYPE, TYPE_CODES[typeS.getSelectedItemPosition()]);
            Prefs.put(this, Prefs.LENGTH, LEN_CODES[lenS.getSelectedItemPosition()]);
            showIdeas(false);
        }));
        gap(col, 10);
        col.addView(btn("Write the script", true, v -> {
            String topic = topicF.getText().toString().trim();
            Prefs.put(this, Prefs.DRAFT, topic);
            Prefs.put(this, Prefs.TYPE, TYPE_CODES[typeS.getSelectedItemPosition()]);
            Prefs.put(this, Prefs.LENGTH, LEN_CODES[lenS.getSelectedItemPosition()]);
            if (topic.length() < 3) { toast("Type an event or a title first."); return; }
            if (Prefs.s(this, Prefs.GEM_KEY).isEmpty()) {
                toast("Add your Gemini API key first — Reel needs it to write the script.");
                showSettings();
                return;
            }
            Project p = new Project();
            p.topic = topic;
            p.lang = lang;
            p.type = TYPE_CODES[typeS.getSelectedItemPosition()];
            p.length = LEN_CODES[lenS.getSelectedItemPosition()];
            p.map = map;
            p.mapSeed = System.currentTimeMillis();
            p.sound = Prefs.s(this, Prefs.MAP_SOUND);
            p.fx = Prefs.s(this, Prefs.MAP_FX).equals("1");
            runWrite(p);
        }));
        gap(col, 10);
        // quote videos have their own section in Studio
        LinearLayout row = row();
        row.addView(weight(btn("Clear", false, v -> { Prefs.put(this, Prefs.DRAFT, ""); showCompose(); })));
        col.addView(row);
    }

    // ================================================================== quotes

    private List<Ai.QuoteCand> quoteCands = new ArrayList<>();
    private EditText quoteF, personF, sourceF, searchF, ownQuoteF, ownPersonF;

    private void showQuotes() {
        screen = "quotes";
        final String lang = Prefs.s(this, Prefs.LANG);
        final boolean ar = lang.equals("ar");
        LinearLayout col = page("Quote videos", false);
        col.addView(label("Famous quotes, checked with Google Search, over a photo that matches the mood and music. "
                + "Ask for a person or a theme, or leave it empty for a surprise.", 14, MUTE));
        gap(col, 8);
        col.addView(label(ar ? "Quote language: العربية (change it on the first screen)" : "Quote language: English (change it on the first screen)", 13, MUTE));
        gap(col, 8);
        searchF = field(ar ? "شخص أو موضوع (اختياري)…" : "A person or a theme (optional)…", ar, 1);
        col.addView(label("Type of quotes", 15, ACC));
        gap(col, 4);
        final LinearLayout chipBox = new LinearLayout(this);
        chipBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(chipBox);
        buildCatChips(chipBox);
        gap(col, 8);
        col.addView(label("Or a person / theme of your own", 13, MUTE));
        col.addView(searchF);
        gap(col, 8);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        final TextView stat = label("", 13, MUTE);

        LinearLayout tc = card();
        tc.addView(label("🔥 Trending people now", 15, ACC));
        tc.addView(label("The 3 most-read quotable people on Wikipedia in the last 2 days. Free — no Gemini used. Tap one to get their quotes.", 12, MUTE));
        gap(tc, 6);
        final TextView tStat = label("", 12, MUTE);
        final LinearLayout tBox = new LinearLayout(this);
        tBox.setOrientation(LinearLayout.VERTICAL);
        final Runnable[] tLoad = new Runnable[1];
        tLoad[0] = () -> loadTrends(lang.equals("ar") ? "ar" : "en", false, tBox, tStat, name -> {
            quoteCat = -1;
            buildCatChips(chipBox);
            searchF.setText(name);
            fetchQuotes(list, stat, lang);
        });
        tc.addView(btn("Show the top 3 trending", false, v -> tLoad[0].run()));
        tc.addView(tStat);
        tc.addView(tBox);
        col.addView(tc);
        gap(col, 8);

        col.addView(btn("Find quotes", true, v -> fetchQuotes(list, stat, lang)));
        gap(col, 8);
        col.addView(stat);
        gap(col, 8);
        col.addView(list);
        gap(col, 12);

        LinearLayout own = card();
        own.addView(label("Or type your own quote", 15, ACC));
        gap(own, 6);
        ownQuoteF = field(ar ? "الاقتباس" : "The quote", ar, 3);
        own.addView(ownQuoteF);
        gap(own, 6);
        ownPersonF = field(ar ? "قاله…" : "Who said it", ar, 1);
        own.addView(ownPersonF);
        gap(own, 8);
        own.addView(btn("Use this quote", false, v -> {
            String q = ownQuoteF.getText().toString().trim(), who = ownPersonF.getText().toString().trim();
            if (q.length() < 8 || who.isEmpty()) { toast("Type the quote and who said it."); return; }
            Ai.QuoteCand qc = new Ai.QuoteCand();
            qc.quote = q;
            qc.person = who;
            qc.title = who + (ar ? " — اقتباس" : " — Quote");
            qc.theme = "peaceful landscape sky";
            qc.era = "old portrait painting man";
            qc.verified = false;
            startQuote(qc, lang);
        }));
        col.addView(own);

        loadQuotes(lang);
        if (!quoteCands.isEmpty()) {
            renderQuotes(list, quoteCands, lang);
            stat.setText("Saved list. Press “Find quotes” to get new ones.");
        }
        else if (Prefs.s(this, Prefs.GEM_KEY).isEmpty()) stat.setText("Add your Gemini API key in Settings first.");
    }

    private static final String[] CAT_NAMES = {"❤️ Love", "🦁 Pride", "🔥 Motivation", "🏆 Success", "⏳ Patience", "🤝 Loyalty",
            "💡 Wisdom", "🌅 Hope", "🙏 Gratitude", "👪 Family", "🏛 Philosophy", "🗿 Stoicism"};
    private static final String[] CAT_QUERIES = {"love and romance", "pride, dignity and self-respect", "motivation and never giving up",
            "success, ambition and hard work", "patience and resilience", "friendship and loyalty", "wisdom about life",
            "hope after hardship", "gratitude", "family and parents",
            "philosophy — great philosophers (Socrates, Nietzsche, Marcus Aurelius, Ibn Khaldun, Al-Ghazali…)",
            "Stoic philosophy (Marcus Aurelius, Seneca, Epictetus)"};
    private int quoteCat = -1;

    /** Big, always-visible category buttons (three per row); the chosen one is highlighted. */
    private void buildCatChips(LinearLayout box) {
        box.removeAllViews();
        for (int r = 0; r < CAT_NAMES.length; r += 3) {
            LinearLayout line = row();
            for (int k = r; k < r + 3 && k < CAT_NAMES.length; k++) {
                final int idx = k;
                if (k > r) gapH(line, 6);
                line.addView(choice(CAT_NAMES[k], quoteCat == k, v -> {
                    quoteCat = quoteCat == idx ? -1 : idx;
                    searchF.setText(quoteCat < 0 ? "" : CAT_QUERIES[quoteCat]);
                    buildCatChips(box);
                }));
            }
            box.addView(line);
            gap(box, 6);
        }
    }

    /** Fills box in place (the page does not scroll back up). Runs only on tap; cached 6 hours. */
    private void loadTrends(String mode, boolean fresh, LinearLayout box, TextView stat, java.util.function.Consumer<String> pick) {
        stat.setText("Checking who is trending…");
        ex.submit(() -> {
            try {
                List<Trends.Person> ps = Trends.top3(this, mode, fresh);
                ui.post(() -> {
                    box.removeAllViews();
                    stat.setText("");
                    for (Trends.Person p : ps) {
                        gap(box, 6);
                        box.addView(btn(p.name, true, v -> pick.accept(p.name)));
                        box.addView(label((p.about.isEmpty() ? "" : p.about + "\n") + Trends.why(p), 12, MUTE));
                    }
                    gap(box, 6);
                    box.addView(btn("Refresh the trending list", false, v -> loadTrends(mode, true, box, stat, pick)));
                });
            } catch (Throwable e) {
                ui.post(() -> stat.setText("Could not get the trending list: " + e.getMessage()));
            }
        });
    }

    private void fetchQuotes(LinearLayout list, TextView stat, String lang) {
        if (Prefs.s(this, Prefs.GEM_KEY).isEmpty()) { toast("Add your Gemini API key first."); showSettings(); return; }
        final String q = searchF.getText().toString().trim();
        stat.setText("Searching for quotes and checking who really said them…");
        final List<String> avoid = new ArrayList<>();
        JSONArray h = Generator.history(this);
        for (int i = Math.max(0, h.length() - 40); i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e != null && e.optString("lang").equals(lang) && !e.optString("topic").isEmpty()) avoid.add(e.optString("topic"));
        }
        for (Ai.QuoteCand qc : quoteCands) avoid.add(qc.quote);
        ex.submit(() -> {
            try {
                List<Ai.QuoteCand> res = Ai.quotes(this, lang, q, avoid);
                ui.post(() -> {
                    if (!screen.equals("quotes")) return;
                    quoteCands = res;
                    saveQuotes(lang, q);
                    stat.setText("Updated " + date(System.currentTimeMillis()) + "."
                            + (Ai.lastQuotesSearched ? "" : "\nQuick mode: no web search (saves your Google quota), so check who said each quote."));
                    renderQuotes(list, res, lang);
                });
            } catch (Throwable e) {
                ui.post(() -> {
                    if (screen.equals("quotes")) stat.setText("Could not get quotes right now.");
                    error(e);
                });
            }
        });
    }

    /** Keeps the last list (even after the app closes) until the next search replaces it. */
    private void saveQuotes(String lang, String query) {
        try {
            JSONArray a = new JSONArray();
            for (Ai.QuoteCand q : quoteCands) {
                a.put(new JSONObject().put("q", q.quote).put("p", q.person).put("s", q.source).put("v", q.voice)
                        .put("t", q.title).put("po", q.portrait).put("er", q.era).put("th", q.theme).put("ok", q.verified).put("ad", q.adSafe)
                        .put("tags", new JSONArray(q.tags)));
            }
            Prefs.put(this, "quotesCache", new JSONObject().put("lang", lang).put("query", query).put("list", a).toString());
        } catch (Exception ignored) { }
    }

    private void loadQuotes(String lang) {
        try {
            JSONObject o = new JSONObject(Prefs.s(this, "quotesCache", "{}"));
            if (!o.optString("lang").equals(lang)) { quoteCands = new ArrayList<>(); return; }
            if (!quoteCands.isEmpty()) return;
            JSONArray a = o.optJSONArray("list");
            List<Ai.QuoteCand> out = new ArrayList<>();
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.optJSONObject(i);
                if (j == null) continue;
                Ai.QuoteCand q = new Ai.QuoteCand();
                q.quote = j.optString("q"); q.person = j.optString("p"); q.source = j.optString("s"); q.voice = j.optString("v");
                q.title = j.optString("t"); q.portrait = j.optString("po"); q.era = j.optString("er"); q.theme = j.optString("th");
                q.verified = j.optBoolean("ok"); q.adSafe = j.optBoolean("ad", true);
                JSONArray tg = j.optJSONArray("tags");
                if (tg != null) for (int k = 0; k < tg.length(); k++) q.tags.add(tg.optString(k));
                out.add(q);
            }
            quoteCands = out;
            if (searchF != null && searchF.getText().length() == 0) searchF.setText(o.optString("query"));
        } catch (Exception ignored) { }
    }

    private void renderQuotes(LinearLayout list, List<Ai.QuoteCand> res, String lang) {
        list.removeAllViews();
        final boolean ar = lang.equals("ar");
        for (Ai.QuoteCand q : res) {
            LinearLayout cv = card();
            Project t = new Project();
            t.topic = q.quote;
            t.lang = lang;
            boolean made = Generator.lastMade(this, t.id()) > 0;
            cv.addView(label(made ? "✓ You already made this" : q.verified ? "✓ Attribution confirmed by search" : "Not checked online — verify who said it",
                    12, made ? AMBER : q.verified ? GREEN : AMBER));
            TextView tv = label("“" + q.quote + "”", ar ? 19 : 17, TXT);
            tv.setPadding(0, dp(4), 0, dp(2));
            tv.setTextDirection(ar ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
            tv.setGravity(ar ? Gravity.RIGHT : Gravity.LEFT);
            cv.addView(tv, new LinearLayout.LayoutParams(-1, -2));
            TextView w = label("— " + q.person + (q.source.isEmpty() ? "" : " · " + q.source), 14, MUTE);
            w.setTextDirection(ar ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
            w.setGravity(ar ? Gravity.RIGHT : Gravity.LEFT);
            cv.addView(w, new LinearLayout.LayoutParams(-1, -2));
            gap(cv, 8);
            cv.addView(btn("Make a video from this quote", false, v -> startQuote(q, lang)));
            list.addView(cv);
        }
    }

    private void startQuote(Ai.QuoteCand q, String lang) {
        Project p = new Project();
        p.type = "quote";
        p.lang = lang;
        p.length = "short";
        p.topic = q.quote;
        p.label = q.person;
        p.source = q.source;
        p.title = q.title;
        p.description = "“" + q.quote + "”\n— " + q.person + (q.source.isEmpty() ? "" : " (" + q.source + ")");
        p.tags = new ArrayList<>(q.tags);
        p.adSafe = q.adSafe;
        p.verified = q.verified;
        p.checked = true;
        p.scenes = new ArrayList<>();
        p.scenes.add(new Project.Scene(q.quote, q.voice, ""));
        project = p;
        p.bookTitle = q.book;
        p.coverCands = new ArrayList<>();
        p.coverPick = -1;
        p.coverLocal = "";
        screen = "progress";
        LinearLayout col = page("Finding photos", false);
        col.addView(label("Looking for free-licence photos that match the quote…", 15, TXT));
        ex.submit(() -> {
            try { ImageFinder.findQuote(p, q.portrait, q.era, q.theme); } catch (Throwable ignored) { }
            ui.post(this::showQuoteReview);
        });
    }

    private void showQuoteReview() {
        screen = "qreview";
        final Project p = project;
        final boolean ar = p.rtl();
        LinearLayout col = page("Review the quote", false);
        boolean blocked = false;
        LinearLayout safe = card();
        safe.addView(label("Earning protection", 17, ACC));
        gap(safe, 6);
        if (p.adSafe) safe.addView(status(GREEN, "Advertiser-friendly: yes."));
        else { blocked = true; safe.addView(status(RED, "Advertiser-friendly: NO — choose another quote.")); }
        if (p.verified) safe.addView(status(GREEN, "Attribution confirmed with Google Search."));
        else safe.addView(status(AMBER, "Attribution not confirmed. Many quotes online are wrongly credited — check who said it before uploading."));
        long last = Generator.lastMade(this, p.id());
        if (last > 0) safe.addView(status(AMBER, "You already made this quote on " + date(last) + "."));
        safe.addView(status(GREEN, "Quotes are short and uncopyrighted; photos are free-licence and credited automatically."));
        col.addView(safe);
        gap(col, 8);

        LinearLayout cv = card();
        cv.addView(label("Quote", 13, MUTE));
        quoteF = field("", ar, 3);
        quoteF.setText(p.scenes.get(0).text);
        cv.addView(quoteF);
        gap(cv, 6);
        cv.addView(label("Who said it", 13, MUTE));
        personF = field("", ar, 1);
        personF.setText(p.label);
        cv.addView(personF);
        gap(cv, 6);
        cv.addView(label("Source (optional)", 13, MUTE));
        sourceF = field("", ar, 1);
        sourceF.setText(p.source);
        cv.addView(sourceF);
        gap(cv, 10);
        cv.addView(label("Background", 13, MUTE));
        final Project.Scene sc0 = p.scenes.get(0);
        LinearLayout bgr = row();
        bgr.addView(weight(choice("📷 Photo", sc0.pick >= 0, v -> {
            if (sc0.cands.isEmpty()) { toast("No photo found — search below, or use a drawn background."); return; }
            collectQuote();
            sc0.pick = Math.max(0, sc0.pick);
            showQuoteReview();
        })));
        gapH(bgr, 6);
        bgr.addView(weight(choice("🎨 Drawn background", sc0.pick < 0, v -> {
            collectQuote();
            sc0.pick = -1;
            showQuoteReview();
        })));
        cv.addView(bgr);
        addPhotoRow(cv, sc0);
        col.addView(cv);
        gap(col, 8);

        LinearLayout lcv = card();
        lcv.addView(label("Quote layout", 15, ACC));
        String[] ln = {"Big, centred (classic)", "Smaller, at the top", "Split: quote on white, photo below", "Photo full screen + quote card"};
        Spinner lsp = spinner(ln, ln[Math.max(0, Math.min(3, p.layout))]);
        lsp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View v, int pos, long id) { p.layout = pos; refreshPreview(); }
            @Override public void onNothingSelected(AdapterView<?> a) { }
        });
        lcv.addView(lsp);
        gap(lcv, 8);
        lcv.addView(label("Preview — roughly how it will look", 12, MUTE));
        quotePreview = new QuotePreview(this, p);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        lcv.addView(quotePreview, plp);
        col.addView(lcv);
        gap(col, 8);
        LinearLayout fcv = card();
        fcv.addView(label("Quote font", 15, ACC));
        final String[] fnames = {"Automatic", "El Messiri", "Reem Kufi", "Markazi", "Amiri (classic)", "Scheherazade", "Bold sans", "Bold serif"};
        final String[] fspecs = {"", "a:ElMessiri.ttf:700", "a:ReemKufi.ttf:700", "a:MarkaziText.ttf:700", "a:Amiri-Bold.ttf",
                "a:ScheherazadeNew-Bold.ttf", "s:sans-serif-black", "s:serif:bold"};
        Spinner fsp = spinner(fnames, fnames[Math.max(0, Arrays.asList(fspecs).indexOf(p.fontSpec))]);
        fsp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View v, int pos, long id) { p.fontSpec = fspecs[pos]; }
            @Override public void onNothingSelected(AdapterView<?> a) { }
        });
        fcv.addView(fsp);
        col.addView(fcv);
        gap(col, 8);

        LinearLayout cap = card();
        cap.addView(label("YouTube title", 13, MUTE));
        titleF = field("", ar, 1);
        titleF.setText(p.title);
        cap.addView(titleF);
        gap(cap, 8);
        cap.addView(label("Description (photo credits are added automatically)", 13, MUTE));
        descF = field("", ar, 4);
        descF.setText(p.description);
        cap.addView(descF);
        gap(cap, 8);
        cap.addView(label("Hashtags (3–5, separated by spaces)", 13, MUTE));
        tagsF = field("", ar, 1);
        tagsF.setText(TextUtils.join(" ", p.tags));
        cap.addView(tagsF);
        col.addView(cap);
        gap(col, 8);
        labelF = null;
        sceneFields.clear();

        final boolean isBlocked = blocked;
        Button go = btn(isBlocked ? "Blocked — see the red item" : "Make the video", true, v -> {
            collectQuote();
            if (isBlocked) { toast("This quote would limit your earnings — choose another."); return; }
            if (p.scenes.get(0).text.length() < 8) { toast("The quote is too short."); return; }
            if (p.title.trim().isEmpty()) { toast("Add a title."); return; }
            startGenerate();
        });
        if (isBlocked) go.setAlpha(0.5f);
        col.addView(go);
        gap(col, 10);
        col.addView(btn("Back to quotes", false, v -> { collectQuote(); showQuotes(); }));
    }

    // ---------------- live preview of the quote layout (schematic, 9:16)

    private View quotePreview;

    private final class QuotePreview extends View {
        private final Project p;
        private final android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private android.graphics.Bitmap cov;
        private String covPath = "";

        QuotePreview(android.content.Context c, Project p) { super(c); this.p = p; }

        @Override protected void onMeasure(int w, int h) {
            int ww = dp(190);
            setMeasuredDimension(ww, ww * 16 / 9);
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float W = getWidth(), H = getHeight(), k = W / 1080f;
            pt.setStyle(android.graphics.Paint.Style.FILL);
            if (p.layout == 3) {
                pt.setColor(0xFF6B5E4F);
                c.drawRoundRect(0, 0, W, H, dp(8), dp(8), pt);
                String q3 = p.scenes.isEmpty() ? "" : p.scenes.get(0).text;
                if (quoteF != null && screen.equals("qreview")) q3 = quoteF.getText().toString();
                android.text.TextPaint tp3 = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                tp3.setColor(0xFF1A1A1A);
                tp3.setTextSize(44 * k * 1.9f);
                int tw3 = (int) (W * 0.76f - 2 * 44 * k * 1.9f);
                android.text.StaticLayout l3 = new android.text.StaticLayout(q3.isEmpty() ? "…" : "«" + q3 + "»", tp3, tw3,
                        android.text.Layout.Alignment.ALIGN_CENTER, 1.2f, 0, false);
                float pad3 = 44 * k * 1.9f, ch3 = l3.getHeight() + 2 * pad3 + 30 * k * 1.9f;
                float top3 = H * 0.56f - ch3 / 2f, left3 = W * 0.12f;
                pt.setColor(0xFFDCD4C4);
                c.drawRoundRect(left3, top3, W * 0.88f, top3 + ch3, dp(6), dp(6), pt);
                c.save();
                c.translate(left3 + pad3, top3 + pad3);
                l3.draw(c);
                c.restore();
                tp3.setColor(0xFFB3262E);
                tp3.setTextSize(28 * k * 1.9f);
                c.drawText("— " + (p.label.isEmpty() ? "Name" : p.label), left3 + pad3, top3 + pad3 + l3.getHeight() + 26 * k * 1.9f, tp3);
                pt.setColor(0x66FFFFFF);
                pt.setTextSize(30 * k * 1.9f);
                c.drawText("photo (full screen)", W / 2f - pt.measureText("photo (full screen)") / 2f, H * 0.2f, pt);
                return;
            }
            if (p.layout == 2) {
                pt.setColor(0xFF6B5E4F);
                c.drawRoundRect(0, 0, W, H, dp(8), dp(8), pt);
                pt.setColor(0xFFFAF8F3);
                c.drawRect(1, 1, W - 1, H * 0.40f, pt);
                String q2 = p.scenes.isEmpty() ? "" : p.scenes.get(0).text;
                if (quoteF != null && screen.equals("qreview")) q2 = quoteF.getText().toString();
                android.text.TextPaint tp2 = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                tp2.setColor(0xFF141414);
                tp2.setFakeBoldText(true);
                tp2.setTextSize(50 * k * 1.9f);
                int tw2 = (int) (W - 2 * 40 * k * 1.9f);
                android.text.StaticLayout l2 = new android.text.StaticLayout(q2.isEmpty() ? "…" : "“" + q2 + "”", tp2, tw2,
                        android.text.Layout.Alignment.ALIGN_CENTER, 1.15f, 0, false);
                c.save();
                c.translate((W - tw2) / 2f, H * 0.05f);
                l2.draw(c);
                c.restore();
                tp2.setTextSize(36 * k * 1.9f);
                String nm = "— " + (p.label.isEmpty() ? "Name" : p.label);
                c.drawText(nm, W / 2f - tp2.measureText(nm) / 2f, Math.min(H * 0.38f, H * 0.05f + l2.getHeight() + 40 * k * 1.9f), tp2);
                pt.setColor(0x66FFFFFF);
                pt.setTextSize(30 * k * 1.9f);
                String ph = "photo";
                c.drawText(ph, W / 2f - pt.measureText(ph) / 2f, H * 0.7f, pt);
                return;
            }
            pt.setColor(0xFF22252B);
            c.drawRoundRect(0, 0, W, H, dp(8), dp(8), pt);
            if (p.layout == 0) { pt.setColor(0x40000000); c.drawRect(0, 0, W, H, pt); }
            else {
                pt.setShader(new android.graphics.LinearGradient(0, 0, 0, H * 0.62f, new int[]{0x90000000, 0x60000000, 0}, new float[]{0, 0.6f, 1}, android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(0, 0, W, H * 0.62f, pt);
                pt.setShader(null);
            }
            String q = p.scenes.isEmpty() ? "" : p.scenes.get(0).text;
            if (quoteF != null && screen.equals("qreview")) q = quoteF.getText().toString();
            float qs = (p.layout == 0 ? 86 : 64) * k * 1.9f;
            android.text.TextPaint tp = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            tp.setColor(0xFFF2EFE8);
            tp.setTextSize(qs);
            tp.setFakeBoldText(true);
            int tw = (int) (W - 2 * 60 * k * 1.9f);
            android.text.StaticLayout ql = new android.text.StaticLayout(q.isEmpty() ? "…" : q, tp, tw,
                    android.text.Layout.Alignment.ALIGN_CENTER, 1.2f, 0, false);
            android.text.TextPaint np = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            np.setColor(0xFFD9B26A);
            np.setTextSize((p.layout == 0 ? 56 : 44) * k * 1.9f);
            String who = p.label.isEmpty() ? "Name" : p.label;
            android.text.StaticLayout nl = new android.text.StaticLayout(who, np, tw,
                    android.text.Layout.Alignment.ALIGN_CENTER, 1f, 0, false);
            float markH = 80 * k * 1.9f * (p.layout == 0 ? 1.4f : 1f);
            float gap = 36 * k * 1.9f;
            float total = markH + ql.getHeight() + gap + nl.getHeight();
            float top = p.layout == 0 ? H * 0.44f - total / 2f : H * 0.11f;
            pt.setColor(0xFFD9B26A);
            pt.setTextSize(markH * 1.6f);
            c.drawText("\u201C", W / 2f - pt.measureText("\u201C") / 2f, top + markH * 1.1f, pt);
            c.save();
            c.translate((W - tw) / 2f, top + markH);
            ql.draw(c);
            c.restore();
            float y = top + markH + ql.getHeight() + gap * 0.5f;
            pt.setColor(0xFFD9B26A);
            c.drawRect(W / 2f - 25 * k * 1.9f, y, W / 2f + 25 * k * 1.9f, y + 2, pt);
            y += gap * 0.5f;
            c.save();
            c.translate((W - tw) / 2f, y);
            nl.draw(c);
            c.restore();
            y += nl.getHeight();

            String cp = !p.coverLocal.isEmpty() && new java.io.File(p.coverLocal).exists() ? p.coverLocal : "";
            boolean haveCover = !cp.isEmpty() || (p.coverPick >= 0 && p.coverPick < p.coverCands.size());
            if (haveCover) {
                if (!cp.equals(covPath)) {
                    covPath = cp;
                    cov = cp.isEmpty() ? null : android.graphics.BitmapFactory.decodeFile(cp, thumbOpts(cp));
                }
                float h = Math.max(140, Math.min(560, p.coverSize)) * k;
                float w = h * (cov != null ? (float) cov.getWidth() / cov.getHeight() : 0.66f);
                float fw = p.coverFrame == 0 ? 0 : 14 * k;
                float cx = W * Math.max(10, Math.min(90, p.coverX)) / 100f;
                float x0 = Math.max(fw + 2, Math.min(W - w - fw - 2, cx - w / 2f));
                float yy = p.coverY > 0 ? Math.max(fw + 2, Math.min(H - h - fw - 2, H * p.coverY / 100f - h / 2f)) : y + 36 * k;
                if (fw > 0) {
                    pt.setColor(p.coverFrame == 1 ? 0xFFFFFFFF : p.coverFrame == 2 ? 0xFFD9B26A : p.coverFrame == 3 ? 0xFF000000 : 0xFF7A8CFF);
                    c.drawRect(x0 - fw, yy - fw, x0 + w + fw, yy + h + fw, pt);
                }
                if (cov != null) c.drawBitmap(cov, null, new android.graphics.RectF(x0, yy, x0 + w, yy + h), null);
                else { pt.setColor(0xFF5A6070); c.drawRect(x0, yy, x0 + w, yy + h, pt); }
            }
            pt.setColor(0x88FFFFFF);
            pt.setTextSize(30 * k * 1.9f);
            String hd = "@channel";
            c.drawText(hd, W / 2f - pt.measureText(hd) / 2f, H * 0.82f, pt);
            pt.setStyle(android.graphics.Paint.Style.STROKE);
            pt.setStrokeWidth(2);
            pt.setColor(0xFF555B66);
            c.drawRoundRect(1, 1, W - 1, H - 1, dp(8), dp(8), pt);
        }
    }

    private void refreshPreview() { if (quotePreview != null) quotePreview.invalidate(); }

    private static final int REQ_COVER = 78;
    private static final int REQ_PHOTO = 79;
    private Project.Scene pendingPhotoScene;

    /** Optional small book cover under the quote: a free-licence one if found, or an image from the device. */
    private void addCoverRow(LinearLayout col, Project p) {
        LinearLayout cv = card();
        cv.addView(label("Book cover (optional)", 15, ACC));
        gap(cv, 4);
        Project.Cand cd = p.coverPick >= 0 && p.coverPick < p.coverCands.size() ? p.coverCands.get(p.coverPick) : null;
        boolean local = !p.coverLocal.isEmpty() && new java.io.File(p.coverLocal).exists();
        if (local) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageBitmap(android.graphics.BitmapFactory.decodeFile(p.coverLocal, thumbOpts(p.coverLocal)));
            cv.addView(iv, new LinearLayout.LayoutParams(dp(70), dp(100)));
            cv.addView(label("Your own image. Make sure you may use it.", 12, MUTE));
        } else if (cd != null) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cv.addView(iv, new LinearLayout.LayoutParams(dp(70), dp(100)));
            loadThumb(iv, cd.thumb.isEmpty() ? cd.url : cd.thumb);
            cv.addView(label(cd.credit, 12, MUTE));
        } else {
            cv.addView(label(p.bookTitle.isEmpty() ? "No book for this quote." : "No free-licence cover found for “" + p.bookTitle
                    + "”. Most covers are copyrighted, so add one yourself only if you may use it.", 12, MUTE));
        }
        gap(cv, 6);
        if (local || cd != null) {
            cv.addView(label("Size", 13, MUTE));
            android.widget.SeekBar sb = new android.widget.SeekBar(this);
            sb.setMax(400);
            sb.setProgress(p.coverSize - 160);
            sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(android.widget.SeekBar s, int v, boolean u) { p.coverSize = 160 + v; refreshPreview(); }
                @Override public void onStartTrackingTouch(android.widget.SeekBar s) { }
                @Override public void onStopTrackingTouch(android.widget.SeekBar s) { }
            });
            cv.addView(sb);
            cv.addView(label("Horizontal position (left ↔ right)", 13, MUTE));
            android.widget.SeekBar sx = new android.widget.SeekBar(this);
            sx.setMax(80);
            sx.setProgress(p.coverX - 10);
            sx.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(android.widget.SeekBar s, int v, boolean u) { p.coverX = 10 + v; refreshPreview(); }
                @Override public void onStartTrackingTouch(android.widget.SeekBar s) { }
                @Override public void onStopTrackingTouch(android.widget.SeekBar s) { }
            });
            cv.addView(sx);
            cv.addView(label("Vertical position (far left = right under the quote)", 13, MUTE));
            android.widget.SeekBar sy = new android.widget.SeekBar(this);
            sy.setMax(90);
            sy.setProgress(p.coverY);
            sy.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(android.widget.SeekBar s, int v, boolean u) { p.coverY = v < 5 ? 0 : v; refreshPreview(); }
                @Override public void onStartTrackingTouch(android.widget.SeekBar s) { }
                @Override public void onStopTrackingTouch(android.widget.SeekBar s) { }
            });
            cv.addView(sy);
            cv.addView(label("Frame around the picture", 13, MUTE));
            String[] fr = {"None", "White", "Gold", "Black", "Accent colour"};
            Spinner fs = spinner(fr, fr[Math.max(0, Math.min(4, p.coverFrame))]);
            fs.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> a, View v, int pos, long id) { p.coverFrame = pos; refreshPreview(); }
                @Override public void onNothingSelected(AdapterView<?> a) { }
            });
            cv.addView(fs);
            gap(cv, 6);
        }
        LinearLayout br = row();
        if (p.coverCands.size() > 1) {
            br.addView(weight(small("Next cover", v -> {
                collectQuote(); p.coverLocal = ""; p.coverPick = (p.coverPick + 1) % p.coverCands.size(); showQuoteReview();
            })));
            gapH(br, 6);
        }
        br.addView(weight(small("From device", v -> {
            collectQuote();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(i, REQ_COVER);
        })));
        if (local || cd != null) {
            gapH(br, 6);
            br.addView(weight(small("No cover", v -> { collectQuote(); p.coverLocal = ""; p.coverPick = -1; showQuoteReview(); })));
        }
        cv.addView(br);
        col.addView(cv);
    }

    private static android.graphics.BitmapFactory.Options thumbOpts(String path) {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(path, o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / s > 400) s *= 2;
        o = new android.graphics.BitmapFactory.Options();
        o.inSampleSize = s;
        return o;
    }

    private void collectQuote() {
        Project p = project;
        if (p == null || p.scenes.isEmpty()) return;
        if (quoteF != null && screen.equals("qreview")) {
            Project.Scene s = p.scenes.get(0);
            String nt = quoteF.getText().toString().trim();
            if (!nt.equals(s.text)) s.voice = "";
            s.text = nt;
            p.topic = nt;
            p.label = personF.getText().toString().trim();
            p.source = sourceF.getText().toString().trim();
        }
        if (titleF != null) p.title = titleF.getText().toString().trim();
        if (descF != null) p.description = descF.getText().toString().trim();
        if (tagsF != null) {
            List<String> t = new ArrayList<>();
            for (String s : tagsF.getText().toString().split("[\\s,،]+")) {
                s = s.replace("#", "").trim();
                if (!s.isEmpty() && t.size() < 5) t.add(s);
            }
            p.tags = t;
        }
    }

    // ---------------- music picker (generated music, or tracks added from the device)

    private static final int REQ_MUSIC = 77;

    private void addMusicPicker(LinearLayout col, Project p) {
        LinearLayout cv = card();
        cv.addView(label("Music", 15, ACC));
        gap(cv, 4);
        cv.addView(label("Tracks you add are used as they are. YouTube cannot be downloaded from inside Reel: download tracks from "
                + "YouTube Studio → Audio Library (prefer “no attribution required”) and add them here.", 12, MUTE));
        gap(cv, 6);
        final JSONArray lib = MusicLib.all(this);
        final List<String> ids = new ArrayList<>(), names = new ArrayList<>();
        ids.add(""); names.add("Default (Settings)");
        ids.add("gen"); names.add("Generated music (original)");
        if (lib.length() > 0) { ids.add("rand"); names.add("Random from my library"); }
        for (int i = 0; i < lib.length(); i++) {
            JSONObject o = lib.optJSONObject(i);
            if (o == null) continue;
            ids.add(o.optString("id")); names.add("♪ " + o.optString("name"));
        }
        int sel = Math.max(0, ids.indexOf(p.musicId));
        Spinner sp = spinner(names.toArray(new String[0]), names.get(sel));
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View v, int pos, long id) { p.musicId = ids.get(pos); }
            @Override public void onNothingSelected(AdapterView<?> a) { }
        });
        cv.addView(sp);
        gap(cv, 6);
        LinearLayout br = row();
        br.addView(weight(small("Add music from device", v -> {
            if (p.type.equals("quote")) collectQuote(); else collect();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("audio/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            pendingCredit = null;
            startActivityForResult(i, REQ_MUSIC);
        })));
        gapH(br, 6);
        br.addView(weight(small("Add music from website", v -> {
            if (p.type.equals("quote")) collectQuote(); else collect();
            askWebsiteTrack();
        })));
        cv.addView(br);
        if (!p.musicId.isEmpty() && !p.musicId.equals("rand") && !p.musicId.equals("gen") && MusicLib.find(this, p.musicId) != null) {
            final String tid = p.musicId;
            String cr = MusicLib.find(this, tid).optString("credit");
            gap(cv, 6);
            cv.addView(label(cr.isEmpty() ? "No credit for this track." : "Credit (shown in the video and the description): " + cr, 12, MUTE));
            gap(cv, 6);
            LinearLayout br2 = row();
            br2.addView(weight(small("Credit", v -> askCredit(tid, p))));
            gapH(br2, 6);
            br2.addView(weight(small("Remove", v -> {
                MusicLib.remove(this, tid);
                p.musicId = "";
                rerenderReview(p);
            })));
            cv.addView(br2);
        }
        col.addView(cv);
    }

    private void askCredit(String id, Project p) {
        final EditText f = new EditText(this);
        f.setHint("e.g. Track name — Artist (leave empty if none is required)");
        JSONObject o = MusicLib.find(this, id);
        if (o != null) f.setText(o.optString("credit"));
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Music credit for the description")
                .setView(f)
                .setPositiveButton("Save", (d, w) -> { MusicLib.setCredit(this, id, f.getText().toString()); rerenderReview(p); })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Credit text waiting for the file the person is about to pick (tracks from a free-music website). */
    private String pendingCredit;

    /** Website tracks: open the site, paste its attribution, then pick the downloaded file. */
    private void askWebsiteTrack() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(label("1. Open the website and download the track.\n2. Copy the attribution the site gives you and paste it below.\n"
                + "3. Tap “Pick downloaded file”. The credit is then shown in the video and added to the description.", 13, MUTE));
        final EditText site = new EditText(this);
        site.setHint("Website address");
        site.setSingleLine(true);
        site.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        site.setText(Prefs.s(this, Prefs.SOUND_SITE, ""));
        box.addView(site);
        box.addView(small("Open website", v -> {
            String u = site.getText().toString().trim();
            if (u.isEmpty()) { toast("Type the website address first."); return; }
            if (!u.startsWith("http")) u = "https://" + u;
            Prefs.put(this, Prefs.SOUND_SITE, u);
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception e) { toast("No browser found."); }
        }));
        final EditText cr = new EditText(this);
        cr.setHint("Paste the attribution, e.g. “Calm Piano” by Artist — CC BY 4.0");
        cr.setMinLines(2);
        box.addView(cr);
        final EditText link = new EditText(this);
        link.setHint("Track page link (optional)");
        link.setSingleLine(true);
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(link);
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Add music from website")
                .setView(box)
                .setPositiveButton("Pick downloaded file", (d, w) -> {
                    String s = site.getText().toString().trim();
                    if (!s.isEmpty()) Prefs.put(this, Prefs.SOUND_SITE, s.startsWith("http") ? s : "https://" + s);
                    String c = cr.getText().toString().trim().replaceAll("\\s*\\n+\\s*", " ");
                    String l = link.getText().toString().trim();
                    if (c.isEmpty()) { toast("Paste the attribution first — the site requires it."); return; }
                    final String full = l.isEmpty() || c.contains(l) ? c : c + " — " + l;
                    String bad = licenceProblem(c);
                    if (bad == null) { pickWebsiteFile(full); return; }
                    new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                            .setTitle("Check the licence")
                            .setMessage(bad)
                            .setPositiveButton("Use anyway", (d2, w2) -> pickWebsiteFile(full))
                            .setNegativeButton("Cancel", null)
                            .show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void pickWebsiteFile(String credit) {
        pendingCredit = credit;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        startActivityForResult(i, REQ_MUSIC);
    }

    /** Licences that don't fit a monetized channel or a video edit. Null when the text looks fine. */
    static String licenceProblem(String credit) {
        String c = " " + credit.replaceAll("[^A-Za-z0-9]+", " ").toUpperCase(Locale.US) + " ";
        if (c.contains(" NC ") || c.contains("NONCOMMERCIAL") || c.contains("NON COMMERCIAL"))
            return "This licence says non-commercial (NC). A monetized channel is commercial use, so this track could cost you "
                    + "your earnings or get a claim. Pick a CC BY or CC0 track instead.";
        if (c.contains(" ND ") || c.contains("NODERIVATIVES") || c.contains("NO DERIVATIVES") || c.contains("NODERIVS"))
            return "This licence says no derivatives (ND). Mixing it under a voice and cutting it to length may count as "
                    + "changing it. A CC BY or CC0 track is safer.";
        return null;
    }

    private void rerenderReview(Project p) {
        if (p.type.equals("quote")) showQuoteReview(); else showReview();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PHOTO && res == Activity.RESULT_OK && data != null && data.getData() != null && project != null && pendingPhotoScene != null) {
            final Uri u = data.getData();
            final Project.Scene sc = pendingPhotoScene;
            ex.submit(() -> {
                try {
                    java.io.File dir = new java.io.File(getFilesDir(), "photos");
                    dir.mkdirs();
                    java.io.File f = new java.io.File(dir, "p" + System.nanoTime() + ".img");
                    try (java.io.InputStream in = getContentResolver().openInputStream(u);
                         java.io.OutputStream out = new java.io.FileOutputStream(f)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while (in != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
                    }
                    android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
                    if (o.outWidth <= 0) throw new Exception("not an image");
                    Project.Cand cd = new Project.Cand();
                    cd.url = f.getAbsolutePath();
                    cd.thumb = cd.url;
                    cd.credit = Project.OWN_PHOTO;
                    ui.post(() -> { sc.cands.add(0, cd); sc.pick = 0; rerenderReview(project); });
                } catch (Exception e) { ui.post(() -> toast("Could not read that image.")); }
            });
            return;
        }
        if (req == REQ_COVER && res == Activity.RESULT_OK && data != null && data.getData() != null && project != null) {
            final Uri u = data.getData();
            ex.submit(() -> {
                try {
                    java.io.File dir = new java.io.File(getFilesDir(), "covers");
                    dir.mkdirs();
                    java.io.File f = new java.io.File(dir, "cover" + System.nanoTime() + ".img");
                    try (java.io.InputStream in = getContentResolver().openInputStream(u);
                         java.io.OutputStream out = new java.io.FileOutputStream(f)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while (in != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
                    }
                    ui.post(() -> { project.coverLocal = f.getAbsolutePath(); showQuoteReview(); });
                } catch (Exception e) { ui.post(() -> toast("Could not read that image.")); }
            });
            return;
        }
        if (req != REQ_MUSIC || res != Activity.RESULT_OK || data == null || project == null) return;
        final List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) uris.add(data.getData());
        final String credit = pendingCredit;
        pendingCredit = null;
        ex.submit(() -> {
            int added = 0;
            String lastId = "";
            for (Uri u : uris) {
                try {
                    String name = "track";
                    try (android.database.Cursor cu = getContentResolver().query(u, null, null, null, null)) {
                        if (cu != null && cu.moveToFirst()) {
                            int ix = cu.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                            if (ix >= 0) name = cu.getString(ix);
                        }
                    }
                    String id = Util.sha1(name + System.nanoTime()).substring(0, 10);
                    java.io.File dir = new java.io.File(getFilesDir(), "music");
                    dir.mkdirs();
                    java.io.File f = new java.io.File(dir, id + ".bin");
                    try (java.io.InputStream in = getContentResolver().openInputStream(u);
                         java.io.OutputStream out = new java.io.FileOutputStream(f)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while (in != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
                    }
                    String shown = name.replaceAll("\\.[A-Za-z0-9]{2,4}$", "");
                    MusicLib.add(this, id, shown, f.getAbsolutePath());
                    if (credit != null) MusicLib.setCredit(this, id, credit);
                    lastId = id;
                    added++;
                } catch (Exception ignored) { }
            }
            final int cnt = added;
            final String lid = lastId;
            ui.post(() -> {
                if (cnt == 0) { toast("Could not read that file."); return; }
                project.musicId = lid;
                toast(cnt + " track" + (cnt > 1 ? "s" : "") + " added" + (credit != null ? " with its credit." : "."));
                rerenderReview(project);
            });
        });
    }

    // ================================================================== ideas

    private void showIdeas(boolean force) {
        screen = "ideas";
        final String lang = Prefs.s(this, Prefs.LANG);
        final boolean ar = lang.equals("ar");
        LinearLayout col = page("Ideas", false);
        col.addView(label("Topics people are talking about and searching for now, plus strong evergreen stories. "
                + "Facts are found with Google Search. Press the button for a fresh list any time.", 14, MUTE));
        gap(col, 10);
        col.addView(label(ar ? "List language: العربية (change it on the first screen)" : "List language: English (change it on the first screen)", 13, MUTE));
        gap(col, 8);
        col.addView(label("Type", 13, MUTE));
        Spinner typeS = spinner(TYPE_NAMES, TYPE_NAMES[Math.max(0, Arrays.asList(TYPE_CODES).indexOf(Prefs.s(this, Prefs.TYPE)))]);
        col.addView(typeS);
        gap(col, 10);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        final TextView stat = label("", 13, MUTE);
        col.addView(btn("Find new ideas", true, v -> {
            Prefs.put(this, Prefs.TYPE, TYPE_CODES[typeS.getSelectedItemPosition()]);
            fetchIdeas(list, stat, lang, TYPE_CODES[typeS.getSelectedItemPosition()]);
        }));
        gap(col, 8);
        col.addView(stat);
        gap(col, 8);
        col.addView(list);

        String type = Prefs.s(this, Prefs.TYPE);
        List<Ai.Idea> cached = force ? null : cachedIdeas(lang, type);
        if (cached != null) {
            stat.setText("Saved list from " + date(cachedIdeasAt()) + ". Press “Find new ideas” to renew it.");
            renderIdeas(list, cached, lang);
        } else if (Prefs.s(this, Prefs.GEM_KEY).isEmpty()) {
            stat.setText("Add your Gemini API key in Settings first.");
        } else {
            fetchIdeas(list, stat, lang, type);
        }
    }

    private void fetchIdeas(LinearLayout list, TextView stat, String lang, String type) {
        if (Prefs.s(this, Prefs.GEM_KEY).isEmpty()) { toast("Add your Gemini API key first."); showSettings(); return; }
        stat.setText("Searching for what people care about right now…");
        final List<String> avoid = new ArrayList<>();
        JSONArray h = Generator.history(this);
        for (int i = Math.max(0, h.length() - 25); i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e != null && e.optString("lang").equals(lang) && !e.optString("topic").isEmpty()) avoid.add(e.optString("topic"));
        }
        for (int i = 0; i < list.getChildCount(); i++) {
            Object tag = list.getChildAt(i).getTag();
            if (tag instanceof String) avoid.add((String) tag);
        }
        ex.submit(() -> {
            try {
                List<Ai.Idea> ideas = Ai.ideas(this, lang, type, avoid);
                ui.post(() -> {
                    if (!screen.equals("ideas")) return;
                    storeIdeas(lang, type, ideas);
                    stat.setText("Updated " + date(System.currentTimeMillis()) + ". Tap “Use this idea” to start a video."
                            + (Ai.lastIdeasSearched ? "" : "\nQuick mode: no web search (saves your Google quota), so topics come from the model's knowledge."));
                    renderIdeas(list, ideas, lang);
                });
            } catch (Throwable e) {
                ui.post(() -> {
                    if (screen.equals("ideas")) stat.setText("Could not get ideas right now.");
                    error(e);
                });
            }
        });
    }

    private void renderIdeas(LinearLayout list, List<Ai.Idea> ideas, String lang) {
        list.removeAllViews();
        final boolean ar = lang.equals("ar");
        List<Ai.Idea> fresh = new ArrayList<>(), old = new ArrayList<>();
        for (Ai.Idea d : ideas) {
            Project t = new Project();
            t.topic = d.topic;
            t.lang = lang;
            if (Generator.lastMade(this, t.id()) > 0) old.add(d); else fresh.add(d);
        }
        List<Ai.Idea> all = new ArrayList<>(fresh);
        all.addAll(old);
        for (Ai.Idea d : all) {
            final boolean made = old.contains(d);
            LinearLayout cv = card();
            cv.setTag(d.topic);
            cv.addView(label(made ? "✓ You already made this" : d.hot ? "🔥 Trending now" : "Evergreen", 12, made ? AMBER : d.hot ? ACC : MUTE));
            TextView t = label(d.topic, ar ? 19 : 17, TXT);
            t.setPadding(0, dp(4), 0, dp(2));
            t.setTextDirection(ar ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
            t.setGravity(ar ? Gravity.RIGHT : Gravity.LEFT);
            cv.addView(t, new LinearLayout.LayoutParams(-1, -2));
            if (!d.why.isEmpty()) {
                TextView w = label(d.why, 14, MUTE);
                w.setTextDirection(ar ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
                w.setGravity(ar ? Gravity.RIGHT : Gravity.LEFT);
                cv.addView(w, new LinearLayout.LayoutParams(-1, -2));
            }
            gap(cv, 8);
            cv.addView(btn("Use this idea", false, v -> {
                Prefs.put(this, Prefs.DRAFT, d.topic);
                if (!d.type.equals("auto")) Prefs.put(this, Prefs.TYPE, d.type);
                showCompose();
            }));
            list.addView(cv);
        }
    }

    private List<Ai.Idea> cachedIdeas(String lang, String type) {
        try {
            JSONObject o = new JSONObject(Prefs.s(this, Prefs.IDEAS, "{}"));
            if (!o.optString("lang").equals(lang) || !o.optString("type").equals(type)) return null;
            if (System.currentTimeMillis() - o.optLong("at") > 6L * 3600 * 1000) return null;
            JSONArray arr = o.optJSONArray("items");
            if (arr == null) return null;
            List<Ai.Idea> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject j = arr.optJSONObject(i);
                if (j == null) continue;
                Ai.Idea d = new Ai.Idea();
                d.topic = j.optString("topic");
                d.why = j.optString("why");
                d.type = j.optString("type", "auto");
                d.hot = j.optBoolean("hot");
                if (!d.topic.isEmpty()) out.add(d);
            }
            return out.isEmpty() ? null : out;
        } catch (Exception e) {
            return null;
        }
    }

    private long cachedIdeasAt() {
        try { return new JSONObject(Prefs.s(this, Prefs.IDEAS, "{}")).optLong("at"); } catch (Exception e) { return 0; }
    }

    private void storeIdeas(String lang, String type, List<Ai.Idea> ideas) {
        try {
            JSONArray arr = new JSONArray();
            for (Ai.Idea d : ideas)
                arr.put(new JSONObject().put("topic", d.topic).put("why", d.why).put("type", d.type).put("hot", d.hot));
            Prefs.put(this, Prefs.IDEAS, new JSONObject().put("lang", lang).put("type", type)
                    .put("at", System.currentTimeMillis()).put("items", arr).toString());
        } catch (Exception ignored) { }
    }

    private void setLang(String l) {
        Prefs.put(this, Prefs.LANG, l);
        showCompose();
    }

    private void runWrite(Project p) {
        showBusy(p.map ? "Looking it up, writing the script and placing it on the map… this takes up to a minute."
                : "Looking it up, writing the script and finding free photos… this takes up to a minute.");
        ex.submit(() -> {
            try {
                Ai.write(this, p);
                if (!p.map && Prefs.s(this, Prefs.PHOTOS).equals("1")) ImageFinder.find(this, p);
                ui.post(() -> { project = p; showReview(); });
            } catch (Throwable e) {
                ui.post(() -> { if (project != null && project.checked && project != p) showReview(); else showCompose(); error(e); });
            }
        });
    }

    private void showReview() {
        if (project.type.equals("quote")) { showQuoteReview(); return; }
        stopRec(false);
        screen = "review";
        final Project p = project;
        final boolean ar = p.rtl();
        LinearLayout col = page("Review the script", false);
        boolean blocked = false;

        // ---------- safety
        LinearLayout safe = card();
        safe.addView(label("Earning protection", 17, ACC));
        gap(safe, 6);
        if (p.adSafe) safe.addView(status(GREEN, "Advertiser-friendly: yes."));
        else {
            blocked = true;
            safe.addView(status(RED, "Advertiser-friendly: NO — " + (p.adIssue.isEmpty() ? "this topic would get limited ads." : p.adIssue)
                    + " Choose another topic, or rewrite."));
        }
        if (!p.sensitive.isEmpty())
            safe.addView(status(AMBER, "Sensitive topic: " + p.sensitive + " Ads may be limited on this one; keep the tone sober."));
        if (!p.sources.isEmpty()) safe.addView(status(GREEN, "Facts checked with search. Sources: " + TextUtils.join(", ", p.sources) + "."));
        if (!p.verified) safe.addView(status(AMBER, "The facts could not be fully confirmed with sources. Check names, dates and numbers yourself before uploading."));
        if (!p.note.isEmpty()) safe.addView(status(AMBER, p.note));
        long last = Generator.lastMade(this, p.id());
        if (last > 0)
            safe.addView(status(AMBER, "You already made a video on this topic on " + date(last)
                    + ". Uploading the same story twice looks repetitive."));
        int today = Generator.madeToday(this);
        if (today >= 3)
            safe.addView(status(AMBER, "You've made " + today + " different Shorts today. A steady pace looks more natural than bursts."));
        safe.addView(status(GREEN, "Originality: your own script and " + (p.map ? "a map drawn for it — the satellite pictures are free to use and credited in the description."
                : "drawn visuals — no stock footage and nothing from other creators.")));
        if (p.map) safe.addView(status(AMBER, "Borders follow who controls the land today (Natural Earth). Look twice at the map when a story touches a disputed area."));
        col.addView(safe);

        // ---------- scenes
        if (p.map) col.addView(soundCard(p));
        double secs = p.map && !p.voiced() ? Generator.plan(p).total : p.words() / (ar ? 2.1 : 2.6) + p.scenes.size() * 0.35;
        col.addView(label("Scenes  ·  about " + (int) Math.round(secs) + " seconds  ·  edit anything", 15, ACC));
        gap(col, 6);
        sceneFields.clear();
        mapViews.clear();
        for (int i = 0; i < p.scenes.size(); i++) {
            Project.Scene s = p.scenes.get(i);
            LinearLayout cv = card();
            cv.addView(label("Scene " + (i + 1), 13, MUTE));
            EditText t = field(ar ? "النص" : "Narration", ar, 2);
            t.setText(s.text);
            cv.addView(t);
            gap(cv, 6);
            EditText bg = field(ar ? "كلمة كبيرة على الشاشة (اختياري)" : "Big word on screen (optional)", ar, 1);
            bg.setText(s.big);
            cv.addView(bg);
            final int idx = i;
            if (p.voiced()) addVoiceRow(cv, s, t);
            EditText[] mf = p.map ? addMapRow(cv, s, ar) : null;
            if (!p.map && Prefs.s(this, Prefs.PHOTOS).equals("1")) addPhotoRow(cv, s);
            TextView rm = label("Remove this scene", 13, RED);
            rm.setPadding(0, dp(8), 0, 0);
            rm.setOnClickListener(x -> {
                collect();
                if (p.scenes.size() <= 2) { toast("At least two scenes are needed."); return; }
                p.scenes.remove(idx);
                showReview();
            });
            cv.addView(rm);
            sceneFields.add(mf == null ? new EditText[]{t, bg} : new EditText[]{t, bg, mf[0], mf[1], mf[2]});
            col.addView(cv);
        }

        // Studio: no music
        gap(col, 6);
        LinearLayout cap = card();
        cap.addView(label("Top label (shown during the video)", 13, MUTE));
        labelF = field("", ar, 1);
        labelF.setText(p.label);
        cap.addView(labelF);
        gap(cap, 8);
        cap.addView(label("YouTube title", 13, MUTE));
        titleF = field("", ar, 1);
        titleF.setText(p.title);
        cap.addView(titleF);
        gap(cap, 8);
        cap.addView(label("Description (sources are added automatically)", 13, MUTE));
        descF = field("", ar, 3);
        descF.setText(p.description);
        cap.addView(descF);
        gap(cap, 8);
        cap.addView(label("Hashtags (3–5, separated by spaces)", 13, MUTE));
        tagsF = field("", ar, 1);
        tagsF.setText(TextUtils.join(" ", p.tags));
        cap.addView(tagsF);
        col.addView(cap);

        gap(col, 6);
        final boolean isBlocked = blocked;
        Button go = btn(isBlocked ? "Blocked — see the red item" : "Make the video", true, v -> {
            collect();
            if (isBlocked) { toast("This topic would limit your earnings — rewrite it or choose another topic."); return; }
            if (p.words() < 25) { toast("The script is too short for a Short — at least about 25 words."); return; }
            if (p.title.trim().isEmpty()) { toast("Add a title."); return; }
            if (rec != null) { stopRec(false); toast("The recording ended. Tap again to make the video."); return; }
            if (p.voiced() && p.sound.equals("mine")) { checkRecordings(p); return; }
            startGenerate();
        });
        if (isBlocked) go.setAlpha(0.5f);
        col.addView(go);
        gap(col, 10);
        col.addView(btn("Write a different script", false, v -> {
            collect();
            Project np = new Project();
            np.topic = p.topic;
            np.lang = p.lang;
            np.type = p.type;
            np.length = p.length;
            np.map = p.map;
            np.mapSeed = System.currentTimeMillis();
            np.sound = p.sound;
            np.fx = p.fx;
            runWrite(np);
        }));
        if (p.map) loadMapPreviews(p);
    }

    // ---------------------------------------------------------------- map videos: the sound

    private LinearLayout soundCard(Project p) {
        LinearLayout k = card();
        k.addView(label("Sound of this video", 17, ACC));
        gap(k, 8);
        LinearLayout r = row();
        String[][] o = {{"phone", "📱 Phone"}, {"mine", "🎙 My voice"}, {"silent", "🔇 Silent"}};
        for (int i = 0; i < o.length; i++) {
            final String code = o[i][0];
            if (i > 0) gapH(r, 6);
            Button b = choice(o[i][1], p.sound.equals(code), v -> {
                collect();
                p.sound = code;
                Prefs.put(this, Prefs.MAP_SOUND, code);
                showReview();
            });
            b.setTextSize(13);
            b.setPadding(dp(4), dp(10), dp(4), dp(10));
            r.addView(weight(b));
        }
        k.addView(r);
        gap(k, 6);
        k.addView(label(p.sound.equals("phone") ? "The phone reads the story: free, no Gemini used. Listen to a scene below before making the video."
                : p.sound.equals("mine") ? "Record each scene below. The map and the captions follow your timing. A quiet room and the phone about 20 cm away sound best."
                : "Text on screen only.", 12, MUTE));
        if (p.sound.equals("phone")) { gap(k, 8); k.addView(small("Choose the phone's voice", v -> pickPhoneVoice(p.lang))); }
        if (p.voiced()) {
            CheckBox f = new CheckBox(this);
            f.setText("Soft effects: camera flights and numbers");
            f.setTextColor(TXT);
            f.setChecked(p.fx);
            f.setOnCheckedChangeListener((b, on) -> { p.fx = on; Prefs.put(this, Prefs.MAP_FX, on ? "1" : "0"); });
            k.addView(f);
        }
        return k;
    }

    private void pickPhoneVoice(String lang) {
        toast("Looking for voices…");
        ex.submit(() -> {
            try {
                List<String[]> vs = Tts.voices(this, lang);
                ui.post(() -> {
                    if (isFinishing()) return;
                    if (vs.isEmpty()) {
                        new AlertDialog.Builder(this).setMessage("This phone has no " + (lang.equals("ar") ? "Arabic" : "English")
                                + " voices to choose from. Install one in the phone's text-to-speech settings, or record your own voice.")
                                .setPositiveButton("OK", null).show();
                        return;
                    }
                    String cur = Prefs.s(this, Prefs.DEV_VOICE + lang);
                    String[] names = new String[vs.size() + 1];
                    names[0] = "Phone's default";
                    int on = 0;
                    for (int i = 0; i < vs.size(); i++) {
                        names[i + 1] = "Voice " + (i + 1) + (vs.get(i)[1].isEmpty() ? "" : "  (needs internet)");
                        if (vs.get(i)[0].equals(cur)) on = i + 1;
                    }
                    // a tap chooses the voice and plays it
                    new AlertDialog.Builder(this).setTitle("Tap a voice to hear it").setSingleChoiceItems(names, on, (d, w) -> {
                        Prefs.put(this, Prefs.DEV_VOICE + lang, w == 0 ? "" : vs.get(w - 1)[0]);
                        speakPhone(lang.equals("ar") ? "هُنَا تَبْدَأُ الحِكَايَةُ، عَلَى ضِفَافِ النِّيلِ." : "This is where the story begins, on the banks of the Nile.", lang);
                    }).setPositiveButton("Done", null).show();
                });
            } catch (Exception e) { ui.post(() -> error(e)); }
        });
    }

    private void speakPhone(String text, String lang) {
        ex.submit(() -> {
            try {
                Tts.Pcm p = Tts.speak(this, text, lang, "device");
                ui.post(() -> { if (screen.equals("review")) play(p); });
            } catch (Exception e) { ui.post(() -> error(e)); }
        });
    }

    /** Under a scene's text: hear the phone read it, or record it yourself. */
    private void addVoiceRow(LinearLayout cv, Project.Scene s, EditText text) {
        gap(cv, 6);
        final Project p = project;
        if (p.sound.equals("phone")) {
            cv.addView(small("▶  Listen", v -> {
                String now = text.getText().toString().trim();
                if (now.isEmpty()) return;
                toast("One moment…");
                speakPhone(now.equals(s.text) ? s.spoken() : now, p.lang);
            }));
            return;
        }
        final TextView st = label("", 12, MUTE);
        final Button[] bs = new Button[2];   // record, play
        final Runnable show = () -> {
            boolean has = VoiceRec.has(this, s.rec);
            boolean old = has && !s.recText.equals(text.getText().toString().trim());
            bs[0].setText(has ? "●  Record again" : "●  Record");
            bs[1].setEnabled(has);
            bs[1].setAlpha(has ? 1f : 0.4f);
            st.setText(!has ? "Not recorded yet." : old ? "The text changed after this recording — record it again."
                    : String.format(Locale.US, "Recorded  ·  %.1f seconds", VoiceRec.seconds(this, s.rec)));
            st.setTextColor(!has ? MUTE : old ? AMBER : GREEN);
        };
        bs[1] = small("▶  Play", v -> {
            if (rec != null) return;
            try { play(VoiceRec.load(this, s.rec)); } catch (Exception e) { error(e); }
        });
        bs[0] = small("", v -> {
            if (rec != null) {
                boolean same = recScene == s;
                stopRec(false);
                if (!same) toast("The other scene's recording ended. Tap Record again.");
                return;
            }
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                return;
            }
            if (player != null) { player.release(); player = null; }
            final String words = text.getText().toString().trim();
            final VoiceRec me = new VoiceRec();
            try {
                me.start(getApplicationContext(), (file, secs, problem) -> ui.post(() -> {
                    if (rec == me) endRec();
                    if (!problem.isEmpty()) toast(problem);
                    else { s.rec = file; s.recText = words; }
                    // the screen may have been redrawn meanwhile: show the new state there
                    if (st.isAttachedToWindow()) show.run();
                    else if (screen.equals("review") && project == p) { collect(); showReview(); }
                }));
            } catch (Exception e) { error(e); return; }
            rec = me;
            recScene = s;
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            bs[0].setText("■  Stop");
            st.setTextColor(RED);
            final long t0 = System.currentTimeMillis();
            recTick = new Runnable() {
                @Override public void run() {
                    if (rec != me) return;
                    st.setText("Recording…  " + (System.currentTimeMillis() - t0) / 1000 + " s   (read the text above)");
                    ui.postDelayed(this, 500);
                }
            };
            recTick.run();
        });
        LinearLayout r = row();
        r.addView(weight(bs[0]));
        gapH(r, 6);
        r.addView(weight(bs[1]));
        cv.addView(r);
        gap(cv, 4);
        cv.addView(st);
        show.run();
    }

    private void endRec() {
        rec = null;
        recScene = null;
        if (recTick != null) ui.removeCallbacks(recTick);
        recTick = null;
        if (gen == null) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** Ends a recording in progress; `drop` throws it away. */
    private void stopRec(boolean drop) {
        VoiceRec r = rec;
        if (r == null) return;
        if (drop) r.cancel(); else r.stop();
        endRec();
    }

    /** Own voice: every scene must be recorded with the words it has now. */
    private void checkRecordings(Project p) {
        StringBuilder miss = new StringBuilder(), changed = new StringBuilder();
        for (int i = 0; i < p.scenes.size(); i++) {
            Project.Scene s = p.scenes.get(i);
            if (!VoiceRec.has(this, s.rec)) miss.append(miss.length() > 0 ? ", " : "").append(i + 1);
            else if (!s.recText.equals(s.text)) changed.append(changed.length() > 0 ? ", " : "").append(i + 1);
        }
        if (miss.length() > 0) { toast("Record your voice for scene " + miss + " first, or choose another sound."); return; }
        if (changed.length() == 0) { startGenerate(); return; }
        new AlertDialog.Builder(this).setMessage("The text of scene " + changed + " changed after you recorded it, so the captions won't match your voice.")
                .setPositiveButton("Use it anyway", (d, w) -> startGenerate()).setNegativeButton("Go back", null).show();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != REQ_MIC) return;
        toast(res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED ? "Ready — tap Record and read the scene."
                : "Without the microphone permission you can't record. Allow it in the phone's app settings, or use the phone's voice.");
    }

    // ---------------------------------------------------------------- map videos: the map of each scene

    private final List<ImageView> mapViews = new ArrayList<>();
    private final java.util.LinkedHashMap<String, Bitmap> mapShots = new java.util.LinkedHashMap<>();
    private final ExecutorService mapEx = Executors.newSingleThreadExecutor();
    private volatile int mapRun;

    /** The scene's real frame, and what is on its map: countries, places, closer or wider. */
    private EditText[] addMapRow(LinearLayout cv, Project.Scene s, boolean ar) {
        gap(cv, 6);
        EditText sl = field(ar ? "وصف الرقم الكبير (اختياري)" : "What the big number is (optional)", ar, 1);
        sl.setText(s.map.statLabel);
        cv.addView(sl);
        gap(cv, 8);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(FIELD);
        iv.setBackground(g);
        iv.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(180), dp(320));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        cv.addView(iv, lp);
        mapViews.add(iv);
        gap(cv, 8);
        LinearLayout r = row();
        r.addView(weight(small("−  Wider", v -> { collect(); s.map.step(-1); showReview(); })));
        gapH(r, 6);
        r.addView(weight(small("+  Closer", v -> { collect(); s.map.step(1); showReview(); })));
        gapH(r, 6);
        r.addView(weight(small("Update map", v -> { collect(); showReview(); })));
        cv.addView(r);
        gap(cv, 8);
        cv.addView(label("Countries that light up (names, separated by commas)", 12, MUTE));
        EditText cf = field(ar ? "مصر، السودان" : "Egypt, Sudan", ar, 1);
        cf.setText(TextUtils.join(ar ? "، " : ", ", countryNames(s.map, ar)));
        cv.addView(cf);
        gap(cv, 6);
        cv.addView(label("Places with a dot (cities, islands, straits…)", 12, MUTE));
        EditText pf = field(ar ? "القاهرة، بورسعيد" : "Cairo, Port Said", ar, 1);
        List<String> names = new ArrayList<>();
        for (MapShot.Place x : s.map.places) names.add(x.name);
        names.addAll(s.map.pending);
        pf.setText(TextUtils.join(ar ? "، " : ", ", names));
        cv.addView(pf);
        if (!s.map.route.isEmpty()) {
            TextView rm = label("Remove the moving line", 13, RED);
            rm.setPadding(0, dp(8), 0, 0);
            rm.setOnClickListener(v -> { collect(); s.map.route.clear(); showReview(); });
            cv.addView(rm);
        }
        return new EditText[]{sl, cf, pf};
    }

    private List<String> countryNames(MapShot m, boolean ar) {
        List<String> out = new ArrayList<>();
        try {
            java.util.Map<String, MapGeo.Country> all = MapGeo.all(this);
            for (String k : m.countries) if (all.containsKey(k)) out.add(all.get(k).name(ar));
        } catch (Exception ignored) { }
        return out;
    }

    /** Reads the map fields of one scene. A name that isn't a country is looked up as a place. */
    private void collectMap(MapShot m, EditText[] f, boolean ar) {
        m.statLabel = f[2].getText().toString().trim();
        List<String> cs = new ArrayList<>(), more = new ArrayList<>();
        List<String> had = countryNames(m, ar), old = new ArrayList<>();
        try { for (String k : m.countries) if (MapGeo.all(this).containsKey(k)) old.add(k); } catch (Exception ignored) { }
        for (String n : f[3].getText().toString().split("[,،\\n]+")) {
            n = n.trim();
            if (n.isEmpty()) continue;
            int at = had.indexOf(n);   // unchanged names keep their exact country
            String k = at >= 0 && at < old.size() ? old.get(at) : MapGeo.find(this, n);
            if (k.isEmpty()) more.add(n); else if (!cs.contains(k)) cs.add(k);
        }
        m.countries = cs;
        List<MapShot.Place> keep = new ArrayList<>();
        List<String> pend = new ArrayList<>();
        List<MapShot.Place> pool = new ArrayList<>(m.places);
        List<String> typed = new ArrayList<>(Arrays.asList(f[4].getText().toString().split("[,،\\n]+")));
        typed.addAll(more);
        for (String n : typed) {
            n = n.trim();
            MapShot.Place found = null;
            for (MapShot.Place x : pool) if (x.name.equals(n)) { found = x; break; }
            if (found != null) { keep.add(found); pool.remove(found); }
            else if (!n.isEmpty() && !pend.contains(n) && keep.size() + pend.size() < 5) pend.add(n);
        }
        m.places = keep;
        m.pending = pend;
    }

    /** Draws the scenes' real frames one after the other; only what changed is drawn again. */
    private void loadMapPreviews(Project p) {
        final int run = ++mapRun;
        final List<ImageView> views = new ArrayList<>(mapViews);
        mapEx.submit(() -> {
            try {
                if (run != mapRun) return;
                List<String> lost = new ArrayList<>();
                boolean any = false;
                for (Project.Scene s : p.scenes) any |= !s.map.pending.isEmpty();
                if (any) lost = MapShot.resolve(p);
                if (!lost.isEmpty()) {
                    String msg = "Not found: " + TextUtils.join(", ", lost) + ". Try another spelling.";
                    ui.post(() -> toast(msg));
                }
                Project q = Project.fromJson(new JSONObject(p.toJson().toString()));   // the screen may change p meanwhile
                List<Integer> todo = new ArrayList<>();
                List<String> keys = new ArrayList<>();
                for (int i = 0; i < q.scenes.size() && i < views.size(); i++) {
                    // the frame depends on this scene, the one before it (camera, colours) and the video's look
                    StringBuilder k = new StringBuilder(q.mapSeed + "|" + q.label + "|" + q.lang + "|" + Prefs.s(this, Prefs.HANDLE) + "|" + i);
                    for (Project.Scene s : q.scenes) k.append('|').append(s.map.countries);
                    k.append(q.scenes.get(i).text).append(q.scenes.get(i).big).append(q.scenes.get(i).map.toJson());
                    String key = Util.sha1(k.toString());
                    keys.add(key);
                    Bitmap have;
                    synchronized (mapShots) { have = mapShots.get(key); }
                    if (have == null) todo.add(i);
                    else { final int at = i; ui.post(() -> { if (run == mapRun) views.get(at).setImageBitmap(have); }); }
                }
                if (todo.isEmpty()) return;
                MapStage.previews(this, q, todo, 540, (i, b) -> {
                    synchronized (mapShots) {
                        mapShots.put(keys.get(i), b);
                        while (mapShots.size() > 24) mapShots.remove(mapShots.keySet().iterator().next());
                    }
                    ui.post(() -> { if (run == mapRun) views.get(i).setImageBitmap(b); });
                    return run == mapRun;
                });
            } catch (Throwable e) {
                ui.post(() -> { if (run == mapRun) toast("The map preview could not be drawn: " + e.getMessage()); });
            }
        });
    }

    /** Shows the photo chosen for a scene, with buttons to try the next one or use a drawn background instead. */
    private void addPhotoSearch(LinearLayout cv, Project.Scene s) {
        gap(cv, 6);
        cv.addView(small("Upload my own photo", v -> {
            if (project.type.equals("quote")) collectQuote(); else collect();
            pendingPhotoScene = s;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(i, REQ_PHOTO);
        }));
        gap(cv, 6);
        final EditText f = plain("Search other photos (English words, e.g. sunrise mountains)", "");
        cv.addView(f);
        cv.addView(small("Search photos", v -> {
            String q = f.getText().toString().trim();
            if (q.isEmpty()) { toast("Type what the photo should show."); return; }
            if (project.type.equals("quote")) collectQuote(); else collect();
            toast("Searching…");
            ex.submit(() -> {
                ImageFinder.findWith(s, q);
                ui.post(() -> {
                    if (s.cands.isEmpty()) toast("Nothing found. " + ImageFinder.lastError);
                    rerenderReview(project);
                });
            });
        }));
    }

    private void addPhotoRow(LinearLayout cv, Project.Scene s) {
        gap(cv, 8);
        Project.Cand cd = s.chosen();
        if (s.cands.isEmpty()) {
            cv.addView(label((s.imageQuery.isEmpty() ? "Drawn background (no photo for this scene)."
                    : "No free-licence photo found for “" + s.imageQuery + "” — a drawn background is used.")
                    + (ImageFinder.lastError.isEmpty() ? "" : "\n(" + ImageFinder.lastError + ")"), 12, MUTE));
            addPhotoSearch(cv, s);
            return;
        }
        LinearLayout r = row();
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable tb = new GradientDrawable();
        tb.setCornerRadius(dp(10));
        tb.setColor(FIELD);
        iv.setBackground(tb);
        iv.setClipToOutline(true);
        r.addView(iv, new LinearLayout.LayoutParams(dp(84), dp(112)));
        gapH(r, 12);
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.addView(label(cd == null ? "No photo — a drawn background is used." : cd.credit, 12, MUTE));
        LinearLayout br = row();
        br.addView(weight(small("Next photo", v -> {
            collect();
            s.pick = (s.pick + 1) % s.cands.size();
            showReview();
        })));
        gapH(br, 6);
        br.addView(weight(small(cd == null ? "Use photo" : "No photo", v -> {
            collect();
            s.pick = cd == null ? 0 : -1;
            showReview();
        })));
        side.addView(br);
        r.addView(side, new LinearLayout.LayoutParams(0, -2, 1));
        cv.addView(r);
        if (cd != null) loadThumb(iv, cd.thumb.isEmpty() ? cd.url : cd.thumb);
        addPhotoSearch(cv, s);
    }

    private void loadThumb(ImageView iv, String url) {
        Bitmap have = thumbs.get(url);
        if (have != null) { iv.setImageBitmap(have); return; }
        ex.submit(() -> {
            try {
                byte[] b = url.startsWith("/") ? java.nio.file.Files.readAllBytes(new java.io.File(url).toPath()) : Net.get(url, 6_000_000);
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length, o);
                int s = 1;
                while (Math.max(o.outWidth, o.outHeight) / s > 400) s *= 2;
                o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = s;
                Bitmap bm = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length, o);
                if (bm == null) return;
                ui.post(() -> {
                    if (thumbs.size() > 40) thumbs.clear();
                    thumbs.put(url, bm);
                    iv.setImageBitmap(bm);
                });
            } catch (Exception ignored) { }
        });
    }

    private void collect() {
        Project p = project;
        if (p == null) return;
        if (p.type.equals("quote")) { collectQuote(); return; }
        for (int i = 0; i < sceneFields.size() && i < p.scenes.size(); i++) {
            Project.Scene s = p.scenes.get(i);
            String nt = sceneFields.get(i)[0].getText().toString().trim();
            if (!nt.equals(s.text)) s.voice = "";   // edited: the vowelled voice text no longer matches
            s.text = nt;
            s.big = sceneFields.get(i)[1].getText().toString().trim();
            if (p.map && sceneFields.get(i).length > 4) collectMap(s.map, sceneFields.get(i), p.rtl());
        }
        List<Project.Scene> keep = new ArrayList<>();
        for (Project.Scene s : p.scenes) if (!s.text.isEmpty()) keep.add(s);
        p.scenes = keep;
        if (labelF != null) p.label = labelF.getText().toString().trim();
        if (titleF != null) p.title = titleF.getText().toString().trim();
        if (descF != null) p.description = descF.getText().toString().trim();
        if (tagsF != null) {
            List<String> t = new ArrayList<>();
            for (String s : tagsF.getText().toString().split("[\\s,،]+")) {
                s = s.replace("#", "").trim();
                if (!s.isEmpty() && t.size() < 5) t.add(s);
            }
            p.tags = t;
        }
    }

    private void startGenerate() {
        stopRec(true);
        if (player != null) { player.release(); player = null; }
        mapRun++;   // stop drawing previews: the video needs the memory
        screen = "progress";
        LinearLayout col = page("Making your Short", false);
        ImageView preview = new ImageView(this);
        preview.setBackgroundColor(CARD);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(216), dp(384));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(preview, lp);
        gap(col, 16);
        TextView st = label("Starting…", 15, TXT);
        st.setGravity(Gravity.CENTER);
        col.addView(st);
        gap(col, 10);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        col.addView(bar, new LinearLayout.LayoutParams(-1, dp(10)));
        gap(col, 8);
        col.addView(label("Keep Studio open while it works. A second look of the same script costs nothing.", 13, MUTE));
        gap(col, 16);
        col.addView(btn("Cancel", false, v -> { if (gen != null) gen.cancelled = true; }));

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final Generator g = new Generator(this, project, (text, pg, pv) -> ui.post(() -> {
            st.setText(text);
            bar.setProgress((int) (pg * 1000));
            if (pv != null) preview.setImageBitmap(pv);
        }));
        gen = g;
        ex.submit(() -> {
            try {
                Generator.Result r = g.run();
                ui.post(() -> { done(); showResult(r.uri, r.title, r.description, r.seconds, false); });
            } catch (InterruptedException e) {
                ui.post(() -> { done(); toast("Cancelled."); showReview(); });
            } catch (Throwable e) {
                ui.post(() -> { done(); showReview(); error(e); });
            }
        });
    }

    private void done() {
        gen = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void showResult(Uri uri, String title, String desc, double sec, boolean fromHistory) {
        screen = fromHistory ? "result-history" : "result";
        final boolean ar = project != null && project.rtl();
        LinearLayout col = page(fromHistory ? "Saved Short" : "Your Short", false);
        FrameLayout box = new FrameLayout(this);
        VideoView vv = new VideoView(this);
        box.addView(vv, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(243), dp(432));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(box, lp);
        boolean exists = videoExists(uri);
        if (exists) {
            vv.setVideoURI(uri);
            vv.setOnPreparedListener(mp -> { mp.setLooping(true); vv.start(); });
            vv.setOnErrorListener((mp, w, e) -> { toast("Preview can't play here — the file is in Movies/Reel."); return true; });
        }
        gap(col, 10);
        TextView info = label(exists ? "Saved in Movies/Reel  ·  " + (int) Math.round(sec) + " seconds"
                : "The video file was deleted from the device — use “Make it again” below.", 13, exists ? MUTE : AMBER);
        info.setGravity(Gravity.CENTER);
        col.addView(info);
        gap(col, 14);

        if (exists) {
            col.addView(btn("Share video", true, v -> shareVideo(uri, title, desc)));
            gap(col, 8);
            col.addView(btn("\uD83D\uDDBC  حفظ صورة من الفيديو (لـ X)", false, v -> app.studio.Snap.open(this, uri, "Reel", title, false)));
            gap(col, 8);
        }
        LinearLayout r1 = row();
        r1.addView(weight(btn("Copy title", false, v -> copy("Title", title))));
        gapH(r1, 8);
        r1.addView(weight(btn("Copy description", false, v -> copy("Description", desc))));
        col.addView(r1);
        gap(col, 8);
        col.addView(btn("Share title + description to an app", false, v -> shareText(title, desc)));
        gap(col, 8);

        LinearLayout cap = card();
        cap.addView(label("Title", 13, MUTE));
        cap.addView(label(title, 18, TXT));
        gap(cap, 8);
        cap.addView(label("Description", 13, MUTE));
        TextView d = label(desc, 16, TXT);
        d.setTextIsSelectable(true);
        cap.addView(d);
        col.addView(cap);

        if (project != null && project.checked && !project.scenes.isEmpty()) {
            col.addView(btn(fromHistory ? "Make it again (new look)" : "Another look (free)", false, v -> { project.mapSeed = System.currentTimeMillis(); startGenerate(); }));
            gap(col, 8);
            if (fromHistory) {
                col.addView(btn("Edit the script and captions", false, v -> showReview()));
                gap(col, 8);
            }
        }
        col.addView(btn("History", false, v -> showLibrary()));
        gap(col, 8);
        col.addView(btn("New video", false, v -> {
            project = null;
            Prefs.put(this, Prefs.DRAFT, "");
            showCompose();
        }));
        if (!fromHistory) {
            gap(col, 14);
            LinearLayout tips = card();
            tips.addView(label("Before you upload", 15, ACC));
            tips.addView(label("• Check the names, dates and numbers once more; you are the publisher.\n"
                    + "• Use the title and description as they are. Don't add unrelated or trending hashtags.\n"
                    + "• One video per story. Post at a steady pace, not in bursts.\n"
                    + "• Reply to comments; it builds a real audience.", 14, TXT));
            col.addView(tips);
        }
    }

    private void showLibrary() {
        screen = "library";
        LinearLayout col = page("History", false);
        JSONArray h = Generator.history(this);
        if (h.length() == 0) col.addView(label("No videos yet. Every Short you make is kept here with its title and description.", 15, MUTE));
        for (int i = h.length() - 1; i >= 0; i--) {
            JSONObject e = h.optJSONObject(i);
            if (e == null) continue;
            final long when = e.optLong("t");
            final Uri u = Uri.parse(e.optString("uri"));
            final String t = e.optString("title"), d = e.optString("desc");
            final double sec = e.optDouble("sec", 0);
            final JSONObject pj = e.optJSONObject("project");

            LinearLayout cv = card();
            LinearLayout top = row();
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable tb = new GradientDrawable();
            tb.setCornerRadius(dp(10));
            tb.setColor(FIELD);
            thumb.setBackground(tb);
            thumb.setClipToOutline(true);
            top.addView(thumb, new LinearLayout.LayoutParams(dp(72), dp(128)));
            gapH(top, 12);
            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.addView(label(t.isEmpty() ? "(no title)" : t, 17, TXT));
            txt.addView(label(date(when) + "  ·  " + (e.optString("lang").equals("ar") ? "العربية" : "English"), 13, MUTE));
            TextView dd = label(d, 14, MUTE);
            dd.setMaxLines(3);
            dd.setEllipsize(TextUtils.TruncateAt.END);
            txt.addView(dd);
            top.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
            cv.addView(top);
            gap(cv, 10);

            LinearLayout b1 = row();
            b1.addView(weight(small("Open", v -> {
                project = pj == null ? null : Project.fromJson(pj);
                showResult(u, t, d, sec, true);
            })));
            gapH(b1, 6);
            b1.addView(weight(small("Share video", v -> {
                if (videoExists(u)) shareVideo(u, t, d); else toast("That video file was deleted — open it and choose “Make it again”.");
            })));
            gapH(b1, 6);
            b1.addView(weight(small("Share text", v -> shareText(t, d))));
            gapH(b1, 6);
            b1.addView(weight(small("Remove", v -> new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                    .setTitle("Remove from history?")
                    .setMessage("The video stays in Movies/Reel unless you also delete it.")
                    .setPositiveButton("Remove", (x, y) -> { Generator.removeHistory(this, when); showLibrary(); })
                    .setNeutralButton("Remove + delete video", (x, y) -> {
                        try { getContentResolver().delete(u, null, null); } catch (Exception ignored) { }
                        Generator.removeHistory(this, when);
                        showLibrary();
                    })
                    .setNegativeButton("Cancel", null)
                    .show())));
            cv.addView(b1);
            col.addView(cv);

            ex.submit(() -> {
                try {
                    Bitmap bm = getContentResolver().loadThumbnail(u, new android.util.Size(216, 384), null);
                    ui.post(() -> thumb.setImageBitmap(bm));
                } catch (Exception ignored) { }
            });
        }
    }

    private boolean videoExists(Uri u) {
        try (android.database.Cursor c = getContentResolver().query(u, new String[]{android.provider.MediaStore.MediaColumns._ID}, null, null, null)) {
            return c != null && c.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }

    private void shareVideo(Uri uri, String title, String desc) {
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("video/mp4");
        s.putExtra(Intent.EXTRA_STREAM, uri);
        s.putExtra(Intent.EXTRA_TITLE, title);
        s.putExtra(Intent.EXTRA_SUBJECT, title);
        s.putExtra(Intent.EXTRA_TEXT, desc);
        s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(s, "Share the Short"));
    }

    private void shareText(String title, String desc) {
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("text/plain");
        s.putExtra(Intent.EXTRA_SUBJECT, title);
        s.putExtra(Intent.EXTRA_TEXT, title + "\n\n" + desc);
        startActivity(Intent.createChooser(s, "Share title and description"));
    }

    private Button small(String s, View.OnClickListener l) {
        Button b = btn(s, false, l);
        b.setTextSize(13);
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        return b;
    }

    private void showSettings() {
        screen = "settings";
        LinearLayout col = page("Settings", false);

        LinearLayout v1 = card();
        v1.addView(label("Voice engine", 17, ACC));
        RadioGroup eng = new RadioGroup(this);
        RadioButton gem = radio("Gemini — natural voices in Arabic and English (recommended)");
        RadioButton az = radio("Azure — reliable, 0.5M characters free every month");
        RadioButton dev = radio("Phone voice — free, no limit, works offline (less natural)");
        eng.addView(gem);
        eng.addView(az);
        eng.addView(dev);
        String curEng = Prefs.s(this, Prefs.ENGINE);
        if (curEng.equals("azure")) az.setChecked(true); else if (curEng.equals("device")) dev.setChecked(true); else gem.setChecked(true);
        v1.addView(eng);
        col.addView(v1);
        v1.setVisibility(View.GONE);   // Studio: no voice

        LinearLayout g = card();
        g.addView(label("Gemini", 17, ACC));
        g.addView(label("Needed to write scripts (with Google Search) even if you use Azure for the voice. "
                + "Get a key at aistudio.google.com → Get API key.", 13, MUTE));
        gap(g, 6);
        EditText gKey = plain("Gemini API key", Prefs.s(this, Prefs.GEM_KEY));
        g.addView(gKey);
        gap(g, 6);
        g.addView(label("Arabic voice", 13, MUTE));
        Spinner vAr = spinner(Prefs.GEMINI_VOICES, Prefs.s(this, Prefs.GEM_VOICE_AR));
        g.addView(vAr);
        gap(g, 6);
        g.addView(label("English voice", 13, MUTE));
        Spinner vEn = spinner(Prefs.GEMINI_VOICES, Prefs.s(this, Prefs.GEM_VOICE_EN));
        g.addView(vEn);
        gap(g, 6);
        g.addView(label("Arabic narration style", 13, MUTE));
        EditText sAr = plain("", Prefs.s(this, Prefs.STYLE_AR));
        sAr.setMinLines(3);
        g.addView(sAr);
        gap(g, 6);
        g.addView(label("English narration style", 13, MUTE));
        EditText sEn = plain("", Prefs.s(this, Prefs.STYLE_EN));
        sEn.setMinLines(3);
        g.addView(sEn);
        gap(g, 6);
        g.addView(label("Voice model", 13, MUTE));
        EditText gModel = plain("", Prefs.s(this, Prefs.GEM_TTS_MODEL));
        g.addView(gModel);
        gap(g, 6);
        g.addView(label("Script model", 13, MUTE));
        EditText gText = plain("", Prefs.s(this, Prefs.GEM_TEXT_MODEL));
        g.addView(gText);
        col.addView(g);
        g.setVisibility(View.GONE);    // Studio: the key is set on the first screen

        LinearLayout a = card();
        a.addView(label("Azure (optional)", 17, ACC));
        a.addView(label("portal.azure.com → create a Speech resource (Free F0) → Keys and Endpoint.", 13, MUTE));
        gap(a, 6);
        EditText aKey = plain("Azure Speech key", Prefs.s(this, Prefs.AZ_KEY));
        a.addView(aKey);
        gap(a, 6);
        EditText aReg = plain("Region (e.g. uaenorth)", Prefs.s(this, Prefs.AZ_REGION));
        a.addView(aReg);
        gap(a, 6);
        a.addView(label("Arabic voice", 13, MUTE));
        Spinner aVAr = spinner(Prefs.AZURE_VOICES_AR, Prefs.s(this, Prefs.AZ_VOICE_AR));
        a.addView(aVAr);
        gap(a, 6);
        a.addView(label("English voice", 13, MUTE));
        Spinner aVEn = spinner(Prefs.AZURE_VOICES_EN, Prefs.s(this, Prefs.AZ_VOICE_EN));
        a.addView(aVEn);
        col.addView(a);
        a.setVisibility(View.GONE);

        LinearLayout ch = card();
        ch.addView(label("Channel", 17, ACC));
        EditText handle = plain("Channel handle shown on the video, e.g. @my_channel", Prefs.s(this, Prefs.HANDLE));
        ch.addView(handle);
        gap(ch, 8);
        RadioGroup amb = new RadioGroup(this);
        RadioButton aMusic = radio("Generated music with a soft beat"), aDrone = radio("Warm drone"),
                aWind = radio("Soft wind"), aNone = radio("Voice only");
        amb.addView(aMusic);
        amb.addView(aDrone);
        amb.addView(aWind);
        amb.addView(aNone);
        String am = Prefs.s(this, Prefs.AMBIENCE);
        if (am.equals("wind")) aWind.setChecked(true); else if (am.equals("none")) aNone.setChecked(true);
        else if (am.equals("drone")) aDrone.setChecked(true); else aMusic.setChecked(true);
        ch.addView(amb);
        amb.setVisibility(View.GONE);   // Studio: no music
        col.addView(ch);

        Runnable save = () -> {
            Prefs.put(this, Prefs.ENGINE, az.isChecked() ? "azure" : dev.isChecked() ? "device" : "gemini");
            Prefs.put(this, Prefs.GEM_KEY, gKey.getText().toString());
            Prefs.put(this, Prefs.GEM_VOICE_AR, (String) vAr.getSelectedItem());
            Prefs.put(this, Prefs.GEM_VOICE_EN, (String) vEn.getSelectedItem());
            Prefs.put(this, Prefs.STYLE_AR, sAr.getText().toString());
            Prefs.put(this, Prefs.STYLE_EN, sEn.getText().toString());
            Prefs.put(this, Prefs.GEM_TTS_MODEL, gModel.getText().toString());
            Prefs.put(this, Prefs.GEM_TEXT_MODEL, gText.getText().toString());
            Prefs.put(this, Prefs.AZ_KEY, aKey.getText().toString());
            Prefs.put(this, Prefs.AZ_REGION, aReg.getText().toString());
            Prefs.put(this, Prefs.AZ_VOICE_AR, (String) aVAr.getSelectedItem());
            Prefs.put(this, Prefs.AZ_VOICE_EN, (String) aVEn.getSelectedItem());
            Prefs.put(this, Prefs.HANDLE, handle.getText().toString());
            Prefs.put(this, Prefs.AMBIENCE, aWind.isChecked() ? "wind" : aNone.isChecked() ? "none" : aDrone.isChecked() ? "drone" : "music");
        };

        LinearLayout tr = row();
        tr.addView(weight(btn("Test Arabic voice", false, v -> testVoice(save, "ar",
                "في مثل هذا اليوم من عام ألف وتسعمائة وتسعة وستين، حدث شيء غيّر مجرى التاريخ."))));
        gapH(tr, 8);
        tr.addView(weight(btn("Test English voice", false, v -> testVoice(save, "en",
                "On this day in nineteen sixty-nine, something happened that changed history."))));
        col.addView(tr);
        tr.setVisibility(View.GONE);
        gap(col, 8);
        col.addView(btn("Save", true, v -> { save.run(); toast("Saved"); showCompose(); }));
    }

    private void testVoice(Runnable save, String lang, String text) {
        save.run();
        toast("Speaking a test line…");
        ex.submit(() -> {
            try {
                Tts.Pcm p = Tts.speak(this, text, lang);
                ui.post(() -> play(p));
            } catch (Exception e) {
                ui.post(() -> error(e));
            }
        });
    }

    private void showBusy(String msg) {
        screen = "progress";
        LinearLayout col = page("Reel", false);
        gap(col, 40);
        ProgressBar pb = new ProgressBar(this);
        col.addView(pb);
        gap(col, 16);
        TextView t = label(msg, 15, TXT);
        t.setGravity(Gravity.CENTER);
        col.addView(t);
    }

    // ================================================================== helpers

    private void play(Tts.Pcm p) {
        if (player != null) { player.release(); player = null; }
        player = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(p.rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(Math.max(2, p.s.length * 2))
                .build();
        player.write(p.s, 0, p.s.length);
        player.play();
    }

    private View engineLine() {
        String eng = Prefs.s(this, Prefs.ENGINE);
        boolean gKey = !Prefs.s(this, Prefs.GEM_KEY).isEmpty();
        boolean aKey = !Prefs.s(this, Prefs.AZ_KEY).isEmpty();
        String txt;
        int color = MUTE;
        if (!gKey) { txt = "No Gemini key yet — add it in Studio's first screen (مفاتيح API)."; color = AMBER; }
        else if (Prefs.s(this, Prefs.STYLE).equals("map")) { txt = "Sound: you choose it for each map video, after the script is written."; }
        else if (true) { txt = "Silent video: text on screen, no voice, no music."; }
        else if (eng.equals("device")) { txt = "Voice: the phone's own voice (free, no limit)."; }
        else if (eng.equals("azure") && !aKey) { txt = "Voice: Azure, but no Azure key yet — open Settings."; color = AMBER; }
        else txt = "Voice: " + (eng.equals("azure") ? "Azure" : "Gemini")
                + "  ·  Arabic " + (eng.equals("azure") ? Prefs.s(this, Prefs.AZ_VOICE_AR) : Prefs.s(this, Prefs.GEM_VOICE_AR))
                + "  ·  English " + (eng.equals("azure") ? Prefs.s(this, Prefs.AZ_VOICE_EN) : Prefs.s(this, Prefs.GEM_VOICE_EN));
        return label(txt, 13, color);
    }

    private ScrollView curScroll;
    private String curScreen = "";

    /** Which of the three Studio steps this screen is (0 = none). */
    private int studioStep() {
        switch (screen) {
            case "compose": case "ideas": case "quotes": return 1;
            case "review": case "qreview": return 2;
            case "progress": return 3;
            default: return screen.startsWith("result") ? 3 : 0;
        }
    }

    private LinearLayout page(String title, boolean settingsButton) {
        // refreshing the same screen (next photo, a choice…) keeps the scroll position instead of jumping to the top
        final int keepY = curScroll != null && curScreen.equals(screen) ? curScroll.getScrollY() : 0;
        curScreen = screen;
        root.removeAllViews();
        ScrollView sv = new ScrollView(this);
        curScroll = sv;
        app.studio.Scroll.keep(sv, "reel|" + screen + "|" + title);   // never jump to the top
        sv.setFillViewport(true);
        if (keepY > 0) sv.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            int tries = 0;
            @Override public void onGlobalLayout() {
                if (sv.getChildAt(0) != null && sv.getChildAt(0).getHeight() > 0) {
                    sv.scrollTo(0, keepY);
                    if (++tries >= 2) sv.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                }
            }
        });
        LinearLayout outer = new LinearLayout(this);
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(18), dp(20), dp(32));
        int maxW = Math.min(getResources().getDisplayMetrics().widthPixels, dp(640));
        outer.addView(col, new LinearLayout.LayoutParams(maxW, -2));
        sv.addView(outer);
        root.addView(sv);

        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        if (!screen.equals("compose") && !screen.equals("progress")) {
            TextView back = label("‹", 30, ACC);
            back.setPadding(0, 0, dp(14), dp(4));
            back.setOnClickListener(v -> onBackPressed());
            head.addView(back);
        }
        TextView t = label(title, 24, ACC);
        t.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (false && settingsButton) {   // Studio: settings sit in the shared top bar
            TextView gear = label("⚙", 26, ACC);
            gear.setPadding(dp(12), 0, 0, 0);
            gear.setOnClickListener(v -> showSettings());
            head.addView(gear);
        }
        col.addView(head);
        gap(col, 12);
        // the same top in every Studio section: history and settings in one place, and the three steps
        if (!screen.equals("progress"))
            col.addView(app.studio.Steps.top(this, studioStep(), screen.equals("library") ? null : this::showLibrary,
                    screen.equals("settings") ? null : this::showSettings));
        return col;
    }

    private TextView label(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private TextView status(int color, String s) {
        TextView t = label("●  " + s, 14, TXT);
        t.setPadding(0, dp(4), 0, dp(4));
        android.text.SpannableString ss = new android.text.SpannableString(t.getText());
        ss.setSpan(new android.text.style.ForegroundColorSpan(color), 0, 1, 0);
        t.setText(ss);
        return t;
    }

    private Button btn(String s, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(primary ? BG : ACC);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(14));
        d.setColor(primary ? ACC : CARD);
        if (!primary) d.setStroke(dp(1), 0x55FF5C4D);
        b.setBackground(d);
        b.setStateListAnimator(null);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return b;
    }

    /** A two-state button used for the language switch. */
    private Button choice(String s, boolean on, View.OnClickListener l) {
        Button b = btn(s, on, l);
        b.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        return b;
    }

    private EditText field(String hint, boolean rtl, int lines) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(MUTE);
        e.setTextColor(TXT);
        e.setTextSize(rtl ? 20 : 16);
        e.setMinLines(lines);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setGravity((lines > 1 ? Gravity.TOP : Gravity.CENTER_VERTICAL) | (rtl ? Gravity.RIGHT : Gravity.LEFT));
        e.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(12));
        d.setColor(FIELD);
        e.setBackground(d);
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        e.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private EditText plain(String hint, String value) {
        EditText e = field(hint, false, 1);
        e.setText(value);
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        return e;
    }

    private Spinner spinner(String[] items, String sel) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(ad);
        int i = Arrays.asList(items).indexOf(sel);
        if (i >= 0) s.setSelection(i);
        return s;
    }

    private RadioButton radio(String s) {
        RadioButton r = new RadioButton(this);
        r.setText(s);
        r.setTextColor(TXT);
        r.setId(View.generateViewId());
        return r;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(16));
        d.setColor(CARD);
        l.setBackground(d);
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        l.setLayoutParams(lp);
        return l;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    private View weight(View v) {
        v.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        return v;
    }

    private void gap(ViewGroup g, int dp) {
        View v = new View(this);
        g.addView(v, new LinearLayout.LayoutParams(1, dp(dp)));
    }

    private void gapH(ViewGroup g, int dp) {
        View v = new View(this);
        g.addView(v, new LinearLayout.LayoutParams(dp(dp), 1));
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void copy(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText(label, text));
        toast(label + " copied");
    }

    private void error(Throwable e) {
        String msg = e.getMessage() == null ? e.toString() : e.getMessage();
        String title = "Something went wrong";
        if (e instanceof Net.HttpError) {
            int code = ((Net.HttpError) e).code;
            if (code == 503 || code == 500 || code == 502 || code == 504) {
                title = "Google's AI is busy right now";
                msg = "This isn't a problem with your topic or your key — Google's servers are overloaded for a moment. "
                    + "Reel already retried several times and tried other models. Wait a minute or two, then press the button again.";
            } else if (code == 429 && Tts.daily((Net.HttpError) e)) {
                title = "Today's voice limit is used up";
                msg = "The free Gemini key allows only a few voice recordings per day (about 10), and today's are finished. "
                    + "Reel now falls back to the phone's own free voice automatically. Other options: (1) wait — it refills in the time Google says below; (2) switch the voice to Azure in Settings; "
                    + "(3) use a paid Gemini key. Quote videos use just one recording each, so this goes further with quotes.\n\nGoogle says: " + msg;
            } else if (code == 429) {
                title = "Usage limit reached";
                msg = "Your Gemini key has hit its limit for now (too many requests, or the free quota is used up). "
                    + "Wait a few minutes and try again, or check your usage at aistudio.google.com.\n\nGoogle says: " + msg;
            } else if (code == 401 || code == 403) {
                title = "Key not accepted";
                msg = "The API key was refused. Open Settings and paste the key again.\n\n(" + msg + ")";
            }
        } else if (e instanceof java.net.UnknownHostException) {
            title = "No internet";
            msg = "The device couldn't reach the internet. Check Wi-Fi and try again.";
        }
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }

    private static String date(long t) {
        return new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(new Date(t));
    }
}
