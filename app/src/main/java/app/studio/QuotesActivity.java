package app.studio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** The Quotes section: pick a quote (Arabic or English), design it, make the video. */
public class QuotesActivity extends Activity {
    private static final int PICK = 7;
    private static final String SEC = "quotes";

    private final ExecutorService work = Executors.newSingleThreadExecutor();     // network + heavy work
    private final ExecutorService draw = Executors.newSingleThreadExecutor();     // previews
    private final ExecutorService thumbs = Executors.newFixedThreadPool(3);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private String screen = "list";

    // list screen
    private String lang, cat = "writers";
    private final HashSet<String> seen = new HashSet<>();
    private List<QuoteSource.Quote> shown = new ArrayList<>();
    private LinearLayout results;
    private TextView status;
    private EditText searchF;

    // design screen
    private QuoteSource.Quote quote;
    private final QuoteRenderer.Look look = new QuoteRenderer.Look();
    private ImageView preview;
    private LinearLayout photoStrip;
    private TextView photoStatus;
    private List<Photos.Photo> photos = new ArrayList<>();
    private int photoPick = -1;
    private String photoCredit = "";
    private boolean uploaded;
    private final HashMap<String, Bitmap> full = new HashMap<>();
    private int gen;                       // preview generation: older renders are dropped
    private Future<?> playing;
    private final List<TextView> styleChips = new ArrayList<>(), fontChips = new ArrayList<>(), cardChips = new ArrayList<>(),
            motionChips = new ArrayList<>(), revealChips = new ArrayList<>();
    private TextView bwChip, srcChip;
    private LinearLayout fontRow;
    private View cardBox, sceneBox;
    private FrameLayout previewFrame;
    private ImageView cardView;
    private int previewW;

    private float padPx() { return QuoteRenderer.CARD_PAD * previewW / QuoteRenderer.LW; }

    private static float clampF(float v, float a, float b) { return Math.max(a, Math.min(b, v)); }
    private final List<TextView> sceneChips = new ArrayList<>();
    private LinearLayout clipStrip;
    private TextView clipStatus;
    private List<StockVideo.Clip> clips = new ArrayList<>();
    private int clipPick = -1, clipPage = 1;
    private String clipQuery = "", clipCredit = "";
    private java.util.concurrent.Future<?> clipJob;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new FrameLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                    in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        setContentView(root);
        lang = Prefs.s(this, "q_lang", "ar");
        loadSeen();
        showList();
        if (Wikiquote.due(this)) renew(null, true);   // once a week, only while you are here
        takeShared(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        takeShared(i);
    }

    /** Text shared from another app becomes the quote right away. */
    private void takeShared(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return;
        String t = i.getStringExtra(Intent.EXTRA_TEXT);
        if (t == null || t.trim().length() < 4) return;
        QuoteSource.Quote q = new QuoteSource.Quote();
        q.text = QuoteSource.clean(t.trim());
        q.lang = Photos.arabic(q.text) ? "ar" : "en";
        showDesign(q);
    }

    @Override
    public void onBackPressed() {
        if (screen.equals("design") || screen.equals("history")) { stopPlay(); showList(); }
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        work.shutdownNow();
        draw.shutdownNow();
        thumbs.shutdownNow();
    }

    // ================================================================== shared bits

    private LinearLayout page(String title) {
        root.removeAllViews();
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        Scroll.keep(sv, "quotes|" + screen);   // never jump to the top
        LinearLayout col = Ui.col(this);
        int p = Ui.dp(this, 18);
        col.setPadding(p, Ui.dp(this, 8), p, Ui.dp(this, 110));
        sv.addView(col);
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = Ui.row(this);
        TextView back = Ui.text(this, "→", 22, Ui.TXT, true);
        back.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6));
        back.setOnClickListener(v -> onBackPressed());
        bar.addView(back);
        bar.addView(Ui.text(this, title, 28, Ui.TXT, true), Ui.weight(1));
        col.addView(bar);
        // the same top as every section: history, settings and the three steps
        int step = screen.equals("list") ? 1 : screen.equals("design") ? 2 : 0;
        col.addView(Steps.top(this, step, screen.equals("history") ? null : this::showHistory, this::showSettings));
        return col;
    }

    private TextView section(LinearLayout col, String s) {
        TextView t = Ui.text(this, s, 16, Ui.GOLD, true);
        col.addView(t);
        Ui.margins(this, t, 2, 18, 2, 8);
        return t;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private boolean ar() { return lang.equals("ar"); }

    // ================================================================== list screen

    private void showList() {
        screen = "list";
        LinearLayout col = page("اقتباسات");

        LinearLayout langs = Ui.row(this);
        TextView a = Ui.chip(this, "عربي", ar(), null), e = Ui.chip(this, "English", !ar(), null);
        a.setOnClickListener(v -> setLang("ar", a, e));
        e.setOnClickListener(v -> setLang("en", a, e));
        langs.addView(a);
        langs.addView(e);
        col.addView(langs);
        Ui.margins(this, langs, 0, 8, 0, 0);

        section(col, "النوع");
        LinearLayout cats = Ui.row(this);
        List<TextView> cc = new ArrayList<>();
        for (int i = 0; i < QuoteSource.CATS.length; i++) {
            String code = QuoteSource.CATS[i];
            TextView t = Ui.chip(this, QuoteSource.CAT_AR[i], code.equals(cat), null);
            t.setOnClickListener(v -> {
                cat = code;
                for (int k = 0; k < cc.size(); k++) Ui.setChip(this, cc.get(k), QuoteSource.CATS[k].equals(cat));
                searchF.setText("");
                next(false);
            });
            cc.add(t);
            cats.addView(t);
        }
        col.addView(Ui.strip(this, cats));

        LinearLayout sr = Ui.row(this);
        searchF = Ui.field(this, "شخص أو موضوع… (دوستويفسكي، الصبر، Seneca)", 1);
        searchF.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchF.setOnEditorActionListener((v, id, ev) -> { next(false); return true; });
        sr.addView(searchF, Ui.weight(1));
        TextView go = Ui.button(this, "بحث", true, v -> next(false));
        sr.addView(go);
        Ui.margins(this, go, 8, 0, 0, 0);
        col.addView(sr);
        Ui.margins(this, sr, 0, 14, 0, 0);

        status = Ui.text(this, "", 12, Ui.MUTE, false);
        col.addView(status);
        Ui.margins(this, status, 2, 8, 2, 0);
        results = Ui.col(this);
        col.addView(results);

        LinearLayout more = Ui.row(this);
        more.addView(Ui.button(this, "غيرهم", false, v -> next(false)), Ui.weight(1));
        TextView ai = Ui.button(this, "✦ جديد بالذكاء", false, v -> next(true));
        LinearLayout.LayoutParams lp = Ui.weight(1);
        lp.setMarginStart(Ui.dp(this, 10));
        more.addView(ai, lp);
        col.addView(more);
        Ui.margins(this, more, 0, 10, 0, 0);

        // renew from Wikiquote
        section(col, "تجديد المكتبة");
        TextView wqInfo = Ui.text(this, libInfo(), 12, Ui.MUTE, false);
        col.addView(wqInfo);
        LinearLayout wr = Ui.row(this);
        EditText addW = Ui.field(this, "أضف كاتب… (مثلاً: Haruki Murakami)", 1);
        wr.addView(addW, Ui.weight(1));
        TextView addB = Ui.button(this, "أضف", false, v -> {
            String w = addW.getText().toString().trim();
            if (w.length() < 3) { toast("اكتب اسم الكاتب."); return; }
            Wikiquote.addWriter(this, w);
            addW.setText("");
            renew(w, false);
        });
        wr.addView(addB);
        Ui.margins(this, addB, 8, 0, 0, 0);
        col.addView(wr);
        Ui.margins(this, wr, 0, 8, 0, 0);
        TextView rn = Ui.button(this, "جدّد المكتبة من ويكي الاقتباس", false, v -> renew(null, false));
        col.addView(rn);
        Ui.margins(this, rn, 0, 8, 0, 0);

        // your own quote
        section(col, "أو اكتب اقتباسك");
        LinearLayout own = Ui.col(this);
        EditText qf = Ui.field(this, "الاقتباس", 3);
        EditText pf = Ui.field(this, "قائله", 1);
        own.addView(qf);
        own.addView(pf);
        Ui.margins(this, pf, 0, 8, 0, 0);
        TextView use = Ui.button(this, "صمّم الفيديو", true, v -> {
            String q = qf.getText().toString().trim();
            if (q.length() < 4) { toast("اكتب الاقتباس الأول."); return; }
            QuoteSource.Quote x = new QuoteSource.Quote();
            x.text = q;
            x.person = pf.getText().toString().trim();
            x.lang = Photos.arabic(q) ? "ar" : "en";
            x.personEn = Photos.arabic(x.person) ? "" : x.person;
            showDesign(x);
        });
        own.addView(use);
        Ui.margins(this, use, 0, 10, 0, 0);
        col.addView(Ui.card(this, own));

        if (shown.isEmpty() || !shown.get(0).lang.equals(lang)) next(false);
        else render(shown);
    }

    private String libInfo() {
        int n = Wikiquote.saved(this, "ar").size() + Wikiquote.saved(this, "en").size();
        long t = Prefs.p(this).getLong("wq_time", 0);
        return "المكتبة بتتجدد لوحدها مرة في الأسبوع من ويكي الاقتباس (مجاني ومن غير Gemini)، وبتحفظ صورة كل كاتب جديد. "
                + (n > 0 ? "جه منه لحد دلوقتي " + n + " اقتباس" + (t > 0 ? "، " + Ui.ago(t).replace("آخر فيديو: ", "آخر تجديد ") : "") + "." : "");
    }

    private boolean renewing;

    /** Brings new writers' quotes (and their photos) from Wikiquote. `quiet` = the weekly one, no messages. */
    private void renew(String writer, boolean quiet) {
        if (renewing) return;
        renewing = true;
        if (!quiet && status != null) status.setText(writer == null ? "بيجيب اقتباسات جديدة من ويكي الاقتباس…" : "بيجيب اقتباسات " + writer + "…");
        new Thread(() -> {
            int n = Wikiquote.refresh(this, writer);
            // keep a portrait of each writer in the app, so it's always there
            if (writer != null) AuthorPhotos.prefetch(this, Photos.arabic(writer) ? writer : "", Photos.arabic(writer) ? "" : writer);
            else {
                int k = 0;
                for (String[] w : Wikiquote.writers(this)) {
                    QuoteSource.Quote q = new QuoteSource.Quote();
                    q.person = w[0]; q.personEn = w[1];
                    if (AuthorPhotos.has(this, q)) continue;
                    AuthorPhotos.prefetch(this, w[0], w[1]);
                    if (++k >= 8) break;   // a few each time, so it stays quick
                }
            }
            ui.post(() -> {
                renewing = false;
                if (!screen.equals("list")) return;
                if (!quiet || n > 0) {
                    status.setText(n > 0 ? "جه " + n + " اقتباس جديد — بيظهروا الأول." : "مجاش جديد دلوقتي (أو مفيش إنترنت) — جرّب تاني أو ضيف كاتب.");
                    if (n > 0) { seenReset(); next(false); }
                }
            });
        }).start();
    }

    private void setLang(String l, TextView a, TextView e) {
        if (l.equals(lang)) return;
        lang = l;
        Prefs.put(this, "q_lang", l);
        Ui.setChip(this, a, ar());
        Ui.setChip(this, e, !ar());
        next(false);
    }

    /** Next 3: from the library when it has them (instant), otherwise — or when asked — from Gemini. */
    private void next(boolean ai) {
        String words = searchF == null ? "" : searchF.getText().toString().trim();
        if (!ai) {
            List<QuoteSource.Quote> lib = QuoteSource.fromLibrary(this, lang, cat, words, seen);
            if (lib.size() >= (words.isEmpty() ? 3 : 1)) {
                status.setText("من المكتبة الجاهزة — فوري ومن غير ما يصرف من حصة Gemini.");
                show(lib);
                return;
            }
        }
        if (Prefs.key(this, SEC).isEmpty()) {
            status.setText("المكتبة خلصت للاختيار ده. حط مفتاح Gemini لقسم الاقتباسات (الشاشة الرئيسية ← مفاتيح API) عشان تجيب جديد.");
            if (!ai) {   // start over: shown ones can come back
                seenReset();
                List<QuoteSource.Quote> lib = QuoteSource.fromLibrary(this, lang, cat, words, seen);
                if (!lib.isEmpty()) show(lib);
            }
            return;
        }
        status.setText("بيجيب 3 اقتباسات جديدة…");
        results.setAlpha(0.4f);
        final String l = lang, c = cat;
        final HashSet<String> avoid = new HashSet<>(seen);
        work.execute(() -> {
            try {
                List<QuoteSource.Quote> r = QuoteSource.fromGemini(this, l, c, words, avoid);
                ui.post(() -> {
                    if (!screen.equals("list")) return;
                    results.setAlpha(1);
                    status.setText("اقتباسات جديدة من Gemini — راجع اسم القائل قبل النشر.");
                    show(r);
                });
            } catch (Exception ex) {
                ui.post(() -> {
                    if (!screen.equals("list")) return;
                    results.setAlpha(1);
                    status.setText(String.valueOf(ex.getMessage()));
                });
            }
        });
    }

    private void seenReset() {
        seen.clear();
        loadSeen();
    }

    private void show(List<QuoteSource.Quote> list) {
        shown = list;
        for (QuoteSource.Quote q : list) seen.add(QuoteSource.norm(q.text));
        render(list);
    }

    private void render(List<QuoteSource.Quote> list) {
        results.removeAllViews();
        for (QuoteSource.Quote q : list) {
            LinearLayout c = Ui.col(this);
            boolean qa = q.lang.equals("ar");
            TextView t = Ui.text(this, q.text, qa ? 19 : 17, Ui.TXT, false);
            t.setTypeface(QuoteRenderer.font(this, qa ? "NotoNaskhArabic.ttf:600" : "Lora.ttf:500"));
            t.setTextDirection(qa ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
            t.setLineSpacing(0, qa ? 1.25f : 1.15f);
            c.addView(t);
            String who = q.person + (q.source.isEmpty() ? "" : (qa ? " — " : " — ") + q.source);
            TextView p = Ui.text(this, who, 13, Ui.GOLD, true);
            p.setTextDirection(qa ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
            c.addView(p);
            Ui.margins(this, p, 0, 8, 0, 0);
            Ui.card(this, c);
            Ui.pressable(this, c, Skin.card(this, 24));
            c.setOnClickListener(v -> showDesign(q));
            results.addView(c);
            Ui.margins(this, c, 0, 10, 0, 0);
        }
    }

    // ------------------------------------------------------------------ history

    private JSONArray hist() {
        try { return new JSONArray(Prefs.s(this, "q_hist", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private void loadSeen() {
        JSONArray h = hist();
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (o != null && o.optJSONObject("q") != null) seen.add(QuoteSource.norm(o.optJSONObject("q").optString("t")));
        }
    }

    private void addHistory(QuoteSource.Quote q, Uri u, String title, String desc) {
        try {
            JSONArray h = hist(), out = new JSONArray();
            out.put(new JSONObject().put("q", q.json()).put("u", u.toString()).put("time", System.currentTimeMillis())
                    .put("title", title).put("desc", desc));
            for (int i = 0; i < h.length() && out.length() < 30; i++) out.put(h.get(i));
            Prefs.put(this, "q_hist", out.toString());
        } catch (Exception ignored) { }
    }

    /** This section's settings: the channel name on the videos and the Gemini key for new quotes. */
    private void showSettings() {
        LinearLayout box = Ui.col(this);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        box.addView(Ui.text(this, "اسم القناة على الفيديو (اختياري)", 13, Ui.MUTE, false));
        EditText h = Ui.field(this, "مثلاً: KNOWLEDGE BNK", 1);
        h.setText(Prefs.s(this, "q_handle", ""));
        box.addView(h);
        TextView kl = Ui.text(this, "مفتاح Gemini (لزرار «جديد بالذكاء» بس)", 13, Ui.MUTE, false);
        box.addView(kl);
        Ui.margins(this, kl, 0, 14, 0, 4);
        EditText k = Ui.field(this, "AIza…", 1);
        k.setText(Prefs.key(this, SEC));
        k.setTextDirection(View.TEXT_DIRECTION_LTR);
        box.addView(k);
        TextView pl = Ui.text(this, "مفتاح Pexels (للمشاهد الحقيقية — مجاني من pexels.com/api)", 13, Ui.MUTE, false);
        box.addView(pl);
        Ui.margins(this, pl, 0, 14, 0, 4);
        EditText px = Ui.field(this, "مفتاح Pexels", 1);
        px.setText(StockVideo.key(this));
        px.setTextDirection(View.TEXT_DIRECTION_LTR);
        box.addView(px);
        AlertDialog d = new AlertDialog.Builder(this, Skin.dialog())
                .setTitle("إعدادات الاقتباسات")
                .setView(box)
                .setPositiveButton("حفظ", (x, y) -> {
                    Prefs.put(this, "q_handle", h.getText().toString());
                    Prefs.setKey(this, SEC, k.getText().toString());
                    Prefs.put(this, "pexels", px.getText().toString());
                    if (screen.equals("design") && look.style == 5 && clips.isEmpty()) loadClips(StockVideo.SCENE_QUERY[look.scene], 1);
                    look.handle = Prefs.s(this, "q_handle", "");
                    toast("اتحفظ");
                })
                .setNegativeButton("إلغاء", null)
                .create();
        d.show();
    }

    /** The videos made in this section, on their own screen. */
    private void showHistory() {
        screen = "history";
        LinearLayout col = page("سجل الاقتباسات");
        JSONArray h = hist();
        if (h.length() == 0) {
            TextView t = Ui.text(this, "لسه معملتش فيديوهات هنا.", 15, Ui.MUTE, false);
            col.addView(t);
            Ui.margins(this, t, 2, 20, 2, 0);
            return;
        }
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (o == null) continue;
            QuoteSource.Quote q = QuoteSource.Quote.from(o.optJSONObject("q") == null ? new JSONObject() : o.optJSONObject("q"));
            LinearLayout r = Ui.col(this);
            TextView t = Ui.text(this, q.text, 14, Ui.TXT, false);
            t.setMaxLines(2);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            r.addView(t);
            r.addView(Ui.text(this, q.person + "  ·  " + Ui.ago(o.optLong("time")).replace("آخر فيديو: ", ""), 12, Ui.MUTE, false));
            r.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
            Ui.pressable(this, r, Skin.card(this, 20));
            String uri = o.optString("u"), title = o.optString("title"), desc = o.optString("desc");
            r.setOnClickListener(v -> done(Uri.parse(uri), title, desc, plainQuote(q.text, q.person)));
            r.setOnLongClickListener(v -> { showDesign(q); return true; });
            col.addView(r);
            Ui.margins(this, r, 0, 6, 0, 0);
        }
        TextView hint = Ui.text(this, "اضغط على فيديو عشان تشغّله أو تشاركه، واضغط مطوّل عشان تعمله تاني بشكل جديد.", 11, Ui.MUTE, false);
        col.addView(hint);
        Ui.margins(this, hint, 2, 6, 2, 0);
    }

    // ================================================================== design screen

    private void showDesign(QuoteSource.Quote q) {
        screen = "design";
        quote = q;
        look.text = q.text;
        look.person = q.person;
        look.source = q.source;
        look.lang = q.lang;
        look.handle = Prefs.s(this, "q_handle", "");
        look.style = Integer.parseInt(Prefs.s(this, "q_style", "0"));
        look.card = Integer.parseInt(Prefs.s(this, "q_card", "0"));
        try { look.cardPos = Float.parseFloat(Prefs.s(this, "q_cardPos", "0.78")); } catch (Exception e) { look.cardPos = 0.78f; }
        try { look.cardX = Float.parseFloat(Prefs.s(this, "q_cardX", "0.5")); } catch (Exception e) { look.cardX = 0.5f; }
        try { look.reveal = Integer.parseInt(Prefs.s(this, "q_reveal", "2")); } catch (Exception e) { look.reveal = 2; }
        try { look.cardColor = Integer.parseInt(Prefs.s(this, "q_cardColor", "0")); } catch (Exception e) { look.cardColor = 0; }
        try { look.cardAlpha = Integer.parseInt(Prefs.s(this, "q_cardAlpha", "100")); } catch (Exception e) { look.cardAlpha = 100; }
        look.scene = Integer.parseInt(Prefs.s(this, "q_scene", "0"));
        look.font = -1;
        look.photo = null;
        look.lay = app.studio.Layout.load(this, SEC);
        look.bw = Prefs.s(this, "q_bw", "0").equals("1");   // colours as they are, unless you pick black & white
        photos = new ArrayList<>();
        photoPick = -1;
        photoCredit = "";
        uploaded = false;
        for (Bitmap b : full.values()) if (b != null && !b.isRecycled()) b.recycle();
        full.clear();
        sceneChips.clear();
        styleChips.clear(); fontChips.clear(); cardChips.clear(); motionChips.clear(); revealChips.clear();

        LinearLayout col = page("التصميم");

        // live preview
        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_XY);
        int pw = Math.min(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 36), Ui.dp(this, 260));
        previewW = pw;
        previewFrame = new FrameLayout(this);
        previewFrame.setBackground(Ui.round(this, 0xFF000000, 16));
        previewFrame.setClipToOutline(true);
        previewFrame.addView(preview, new FrameLayout.LayoutParams(-1, -1));
        // the card is its own layer on top of the preview: dragging it just moves it, so it follows the finger smoothly
        cardView = new ImageView(this);
        cardView.setScaleType(ImageView.ScaleType.FIT_XY);
        cardView.setVisibility(View.GONE);
        previewFrame.addView(cardView, new FrameLayout.LayoutParams(1, 1));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(pw, Math.round(pw * 16f / 9f));
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        plp.topMargin = Ui.dp(this, 10);
        col.addView(previewFrame, plp);
        preview.setOnClickListener(v -> togglePlay());
        cardView.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy, sx, sy;
            boolean moved;
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                        dx = v.getX() - e.getRawX();
                        dy = v.getY() - e.getRawY();
                        sx = e.getRawX();
                        sy = e.getRawY();
                        moved = false;
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE: {
                        if (Math.abs(e.getRawX() - sx) + Math.abs(e.getRawY() - sy) > Ui.dp(QuotesActivity.this, 3)) moved = true;
                        // free in every direction, right up to the edges of the frame
                        float pad = padPx();
                        float fw = previewW, fh = previewW * 16f / 9f;
                        float x = clampF(e.getRawX() + dx, -pad, fw - v.getWidth() + pad);
                        float y = clampF(e.getRawY() + dy, -pad, fh - v.getHeight() + pad);
                        v.setX(x);
                        v.setY(y);
                        return true;
                    }
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL:
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                        if (moved) {
                            float pad = padPx();
                            float cw = v.getWidth() - 2 * pad, ch = v.getHeight() - 2 * pad;
                            float roomX = previewW - cw, roomY = previewW * 16f / 9f - ch;
                            look.cardX = roomX <= 0 ? 0.5f : clampF((v.getX() + pad) / roomX, 0, 1);
                            look.cardPos = roomY <= 0 ? 0.5f : clampF((v.getY() + pad) / roomY, 0, 1);
                            Prefs.put(QuotesActivity.this, "q_cardX", String.valueOf(look.cardX));
                            Prefs.put(QuotesActivity.this, "q_cardPos", String.valueOf(look.cardPos));
                            renderPreview();
                        } else if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                            togglePlay();
                        }
                        return true;
                }
                return false;
            }
        });
        TextView placeBtn = Ui.button(this, "\uD83D\uDCD0  رتّب أماكن الكلام والصورة", false, v -> openPlace());
        col.addView(placeBtn);
        Ui.margins(this, placeBtn, 0, 8, 0, 0);
        TextView ph = Ui.text(this, "المعاينة هي نفس الفيديو بالظبط (آخر لقطة فيه). اضغط عليها عشان تشوف الحركة.", 11, Ui.MUTE, false);
        ph.setGravity(Gravity.CENTER);
        col.addView(ph);
        Ui.margins(this, ph, 0, 6, 0, 0);

        // the words
        section(col, "النص");
        EditText tf = Ui.field(this, "الاقتباس", 2);
        tf.setText(q.text);
        tf.setTextDirection(q.lang.equals("ar") ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        col.addView(tf);
        EditText pf = Ui.field(this, "قائله", 1);
        pf.setText(q.person);
        col.addView(pf);
        Ui.margins(this, pf, 0, 8, 0, 0);
        EditText sf = Ui.field(this, "المصدر (كتاب، رواية…) — اختياري", 1);
        sf.setText(q.source);
        col.addView(sf);
        Ui.margins(this, sf, 0, 8, 0, 0);
        tf.addTextChangedListener(watch(s -> { look.text = s.trim(); look.lang = Photos.arabic(s) ? "ar" : "en"; refresh(); }));
        pf.addTextChangedListener(watch(s -> { look.person = s.trim(); refresh(); }));
        sf.addTextChangedListener(watch(s -> { look.source = s.trim(); refresh(); }));

        // style
        section(col, "الشكل");
        LinearLayout st = Ui.row(this);
        for (int i = 0; i < QuoteRenderer.STYLE_NAMES.length; i++) {
            final int idx = i;
            TextView t = Ui.chip(this, QuoteRenderer.STYLE_NAMES[i], look.style == i, v -> {
                look.style = idx;
                Prefs.put(this, "q_style", String.valueOf(idx));
                look.font = -1;
                pick(styleChips, idx);
                pick(fontChips, -1);
                cardBox.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
                sceneBox.setVisibility(idx == 5 ? View.VISIBLE : View.GONE);
                if (idx == 5 && clips.isEmpty()) loadClips(StockVideo.SCENE_QUERY[look.scene], 1);
                refresh();
            });
            styleChips.add(t);
            st.addView(t);
        }
        col.addView(Ui.strip(this, st));

        // card colour
        LinearLayout cb = Ui.col(this);
        TextView cl = Ui.text(this, "لون البطاقة", 12, Ui.MUTE, false);
        cb.addView(cl);
        Ui.margins(this, cl, 2, 10, 2, 6);
        LinearLayout cr = Ui.row(this);
        for (int i = 0; i < QuoteRenderer.CARD_NAMES.length; i++) {
            final int idx = i;
            TextView t = Ui.chip(this, QuoteRenderer.CARD_NAMES[i], look.cardColor == 0 && look.card == i, v -> {
                look.card = idx;
                look.cardColor = 0;
                Prefs.put(this, "q_card", String.valueOf(idx));
                Prefs.put(this, "q_cardColor", "0");
                pick(cardChips, idx);
                markSwatch();
                refresh();
            });
            cardChips.add(t);
            cr.addView(t);
        }
        cb.addView(cr);

        // your own colour: ready swatches + any colour you like
        TextView ol = Ui.text(this, "أو لون من عندك", 12, Ui.MUTE, false);
        cb.addView(ol);
        Ui.margins(this, ol, 2, 12, 2, 6);
        LinearLayout swr = Ui.row(this);
        swr.setGravity(Gravity.CENTER_VERTICAL);
        swatches.clear();
        for (int col0 : QuoteRenderer.CARD_SWATCH) {
            View sw = new View(this);
            sw.setTag(col0);
            sw.setOnClickListener(v -> setCardColor(col0));
            swatches.add(sw);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34));
            sl.setMarginEnd(Ui.dp(this, 8));
            swr.addView(sw, sl);
        }
        TextView any = Ui.chip(this, "🎨 لون تاني", false, v -> pickAnyColor());
        swr.addView(any);
        cb.addView(Ui.strip(this, swr));
        markSwatch();
        LinearLayout alphaRow = Ui.slider(this, "قوة اللون", 70, look.cardAlpha - 30, new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int v, boolean user) {
                if (!user) return;
                look.cardAlpha = 30 + v;
                refresh();
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) { Prefs.put(QuotesActivity.this, "q_cardAlpha", String.valueOf(look.cardAlpha)); }
        });
        cb.addView(alphaRow);
        Ui.margins(this, alphaRow, 0, 10, 0, 0);

        TextView ch = Ui.text(this, "اسحب البطاقة بصباعك على المعاينة لأي مكان — لحد آخر الصورة من كل ناحية", 11, Ui.MUTE, false);
        cb.addView(ch);
        cardBox = cb;
        cardBox.setVisibility(look.style == 0 ? View.VISIBLE : View.GONE);
        col.addView(cb);

        // moving scenes (style "مشاهد متحركة")
        LinearLayout sb = Ui.col(this);
        TextView sl = Ui.text(this, "المشهد (بيتحرك في الفيديو — الصورة مش بتستخدم معاه)", 12, Ui.MUTE, false);
        sb.addView(sl);
        Ui.margins(this, sl, 2, 10, 2, 6);
        LinearLayout sr = Ui.row(this);
        for (int i = 0; i < Scene.NAMES.length; i++) {
            final int idx = i;
            TextView t = Ui.chip(this, Scene.NAMES[i], look.scene == i, v -> {
                look.scene = idx;
                Prefs.put(this, "q_scene", String.valueOf(idx));
                pick(sceneChips, idx);
                loadClips(StockVideo.SCENE_QUERY[idx], 1);
                refresh();
            });
            sceneChips.add(t);
            sr.addView(t);
        }
        sb.addView(Ui.strip(this, sr));
        // real filmed versions of the scene (Pexels): three at a time
        clipStatus = Ui.text(this, "", 12, Ui.MUTE, false);
        sb.addView(clipStatus);
        Ui.margins(this, clipStatus, 2, 10, 2, 0);
        clipStrip = Ui.row(this);
        clipStrip.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        sb.addView(Ui.strip(this, clipStrip));
        LinearLayout cs = Ui.row(this);
        EditText cq = Ui.field(this, "دوّر على فيديو خلفية… (snow, rain, sea)", 1);
        cq.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        Runnable cSearch = () -> { String cqs = cq.getText().toString().trim(); if (!cqs.isEmpty()) loadClips(cqs, 1); };
        cq.setOnEditorActionListener((v, id, ev) -> { cSearch.run(); return true; });
        cs.addView(cq, Ui.weight(1));
        TextView cgo = Ui.button(this, "بحث", false, v -> cSearch.run());
        cs.addView(cgo);
        Ui.margins(this, cgo, 8, 0, 0, 0);
        TextView cmore = Ui.button(this, "غيرهم", false, v -> loadClips(clipQuery.isEmpty() ? StockVideo.SCENE_QUERY[look.scene] : clipQuery, clipPage + 1));
        cs.addView(cmore);
        Ui.margins(this, cmore, 8, 0, 0, 0);
        sb.addView(cs);
        Ui.margins(this, cs, 0, 8, 0, 0);
        sceneBox = sb;
        sceneBox.setVisibility(look.style == 5 ? View.VISIBLE : View.GONE);
        col.addView(sb);

        // photo
        section(col, "الصورة");
        photoStatus = Ui.text(this, "بيدوّر على صورة " + (q.person.isEmpty() ? "مناسبة" : q.person) + "…", 12, Ui.MUTE, false);
        col.addView(photoStatus);
        photoStrip = Ui.row(this);
        photoStrip.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        photoScroll = Ui.strip(this, photoStrip);
        col.addView(photoScroll);
        // a clear upload button, always visible (also before the search finishes)
        TextView upBtn = Ui.button(this, "\uD83D\uDCF7  ارفع صورة من الموبايل", false, v -> pickImage());
        col.addView(upBtn);
        Ui.margins(this, upBtn, 0, 8, 0, 0);
        LinearLayout ps = Ui.row(this);
        EditText pq = Ui.field(this, "دوّر على صورة… (اسم، مكان، لوحة)", 1);
        pq.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        Runnable doSearch = () -> {
            String s = pq.getText().toString().trim();
            if (!s.isEmpty()) searchPhotos(s);
        };
        pq.setOnEditorActionListener((v, id, ev) -> { doSearch.run(); return true; });
        ps.addView(pq, Ui.weight(1));
        TextView pg = Ui.button(this, "بحث", false, v -> doSearch.run());
        ps.addView(pg);
        Ui.margins(this, pg, 8, 0, 0, 0);
        col.addView(ps);
        Ui.margins(this, ps, 0, 8, 0, 0);
        LinearLayout pr = Ui.row(this);
        bwChip = Ui.chip(this, "أبيض وأسود", look.bw, v -> { look.bw = !look.bw; Prefs.put(this, "q_bw", look.bw ? "1" : "0"); Ui.setChip(this, bwChip, look.bw); refresh(); });
        pr.addView(bwChip);
        col.addView(pr);
        Ui.margins(this, pr, 0, 10, 0, 0);
        col.addView(Ui.slider(this, "التعتيم", 100, Math.round(look.dark * 100), Ui.onRelease(v -> { look.dark = v / 100f; refresh(); })));

        // font
        section(col, "الخط");
        fontRow = Ui.row(this);
        col.addView(Ui.strip(this, fontRow));
        fillFonts();
        col.addView(Ui.slider(this, "حجم النص", 60, Math.round((look.textScale - 0.7f) * 100), Ui.onRelease(v -> { look.textScale = 0.7f + v / 100f; refresh(); })));
        LinearLayout tr = Ui.row(this);
        srcChip = Ui.chip(this, "اكتب المصدر", look.showSource, v -> { look.showSource = !look.showSource; Ui.setChip(this, srcChip, look.showSource); refresh(); });
        tr.addView(srcChip);
        col.addView(tr);
        Ui.margins(this, tr, 0, 6, 0, 0);

        // motion
        section(col, "الحركة");
        LinearLayout mr = Ui.row(this);
        String[] mn = {"زووم هادي للداخل", "زووم للخارج", "ثابتة"};
        for (int i = 0; i < mn.length; i++) {
            final int idx = i;
            TextView t = Ui.chip(this, mn[i], look.motion == i, v -> { look.motion = idx; pick(motionChips, idx); refresh(); });
            motionChips.add(t);
            mr.addView(t);
        }
        col.addView(Ui.strip(this, mr));
        LinearLayout rr = Ui.row(this);
        String[] rn = {"النص سطر سطر", "النص مرة واحدة", "ظاهر من الأول"};
        for (int i = 0; i < rn.length; i++) {
            final int idx = i;
            TextView t = Ui.chip(this, rn[i], look.reveal == i, v -> { look.reveal = idx; Prefs.put(this, "q_reveal", String.valueOf(idx)); pick(revealChips, idx); refresh(); });
            revealChips.add(t);
            rr.addView(t);
        }
        View rs = Ui.strip(this, rr);
        col.addView(rs);
        Ui.margins(this, rs, 0, 8, 0, 0);
        TextView dl = Ui.text(this, durLabel(), 12, Ui.MUTE, false);
        col.addView(Ui.slider(this, "المدة", 16, look.seconds == 0 ? 0 : look.seconds - 4, Ui.onRelease(v -> {
            look.seconds = v == 0 ? 0 : v + 4;
            dl.setText(durLabel());
        })));
        col.addView(dl);

        // channel name
        section(col, "اسم القناة على الفيديو (اختياري)");
        EditText hf = Ui.field(this, "مثلاً: KNOWLEDGE BNK", 1);
        hf.setText(look.handle);
        hf.addTextChangedListener(watch(s -> { look.handle = s.trim(); Prefs.put(this, "q_handle", s); refresh(); }));
        col.addView(hf);

        // the button stays at the bottom of the screen
        LinearLayout bottom = Ui.row(this);
        TextView still = Ui.button(this, "🖼 احفظ صورة", false, v -> saveImage());
        still.setTextSize(16);
        bottom.addView(still, Ui.weight(1));
        TextView make = Ui.button(this, "اعمل الفيديو", true, v -> make());
        make.setTextSize(17);
        bottom.addView(make, Ui.weight(1.4f));
        Ui.margins(this, make, 10, 0, 0, 0);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        int m = Ui.dp(this, 16);
        mlp.setMargins(m, 0, m, m);
        bottom.setElevation(Ui.dp(this, 8));
        root.addView(bottom, mlp);

        look.clip = null;
        clips = new ArrayList<>();
        clipPick = -1;
        clipCredit = "";
        refresh();
        stripToStart = true;
        buildStrip();
        findPhotos();
        if (look.style == 5) loadClips(StockVideo.SCENE_QUERY[look.scene], 1);
    }

    private String durLabel() {
        return look.seconds == 0 ? "المدة: تلقائي حسب طول الاقتباس (" + look.durationSec() + " ث)" : "المدة: " + look.seconds + " ثانية";
    }

    private void fillFonts() {
        fontRow.removeAllViews();
        fontChips.clear();
        boolean a = look.ar();
        String[] names = a ? QuoteRenderer.FONT_AR : QuoteRenderer.FONT_EN;
        String[] specs = a ? QuoteRenderer.FONT_AR_SPEC : QuoteRenderer.FONT_EN_SPEC;
        int cur = look.font >= 0 ? look.font : QuoteRenderer.STYLE_FONT[look.style][a ? 0 : 1];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = Ui.chip(this, names[i], cur == i, v -> { look.font = idx; pick(fontChips, idx); refresh(); });
            t.setTypeface(QuoteRenderer.font(this, specs[i]));
            fontChips.add(t);
            fontRow.addView(t);
        }
    }

    /** Lights one chip of a group (-1 = the style's own font). */
    private final List<View> swatches = new ArrayList<>();

    /** Round colour dots; the chosen one gets a gold ring. */
    private void markSwatch() {
        for (View v : swatches) {
            int col0 = (Integer) v.getTag();
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(col0);
            boolean on = look.cardColor == col0;
            g.setStroke(Ui.dp(this, on ? 3 : 1), on ? Ui.GOLD : Ui.LINE);
            v.setBackground(g);
        }
    }

    private void setCardColor(int col0) {
        look.cardColor = 0xFF000000 | col0;
        Prefs.put(this, "q_cardColor", String.valueOf(look.cardColor));
        pick(cardChips, -1);
        markSwatch();
        refresh();
    }

    /** Any colour: hue, colour strength and light/dark, with a live sample. */
    private void pickAnyColor() {
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(look.cardColor != 0 ? look.cardColor : 0xFFEBE1C9, hsv);
        LinearLayout box = Ui.col(this);
        int p = Ui.dp(this, 18);
        box.setPadding(p, p, p, 0);
        View sample = new View(this);
        box.addView(sample, new LinearLayout.LayoutParams(-1, Ui.dp(this, 56)));
        Runnable paint = () -> sample.setBackground(Ui.round(this, android.graphics.Color.HSVToColor(hsv), 14));
        paint.run();
        int[][] spec = {{360, Math.round(hsv[0])}, {100, Math.round(hsv[1] * 100)}, {100, Math.round(hsv[2] * 100)}};
        String[] names = {"اللون", "التشبّع", "الفاتح/الغامق"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout r = Ui.slider(this, names[i], spec[i][0], spec[i][1], new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(android.widget.SeekBar sb, int v, boolean user) {
                    if (idx == 0) hsv[0] = v; else hsv[idx] = v / 100f;
                    paint.run();
                }
                @Override public void onStartTrackingTouch(android.widget.SeekBar sb) { }
                @Override public void onStopTrackingTouch(android.widget.SeekBar sb) { }
            });
            box.addView(r);
            Ui.margins(this, r, 0, 12, 0, 0);
        }
        Fonts.follow(box);
        new android.app.AlertDialog.Builder(this)
                .setTitle("لون البطاقة")
                .setView(box)
                .setPositiveButton("تمام", (d, w) -> setCardColor(android.graphics.Color.HSVToColor(hsv)))
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void pick(List<TextView> group, int idx) {
        if (group == fontChips) {
            boolean a = look.ar();
            int cur = idx >= 0 ? idx : QuoteRenderer.STYLE_FONT[look.style][a ? 0 : 1];
            String[] specs = a ? QuoteRenderer.FONT_AR_SPEC : QuoteRenderer.FONT_EN_SPEC;
            for (int i = 0; i < group.size(); i++) {
                Ui.setChip(this, group.get(i), i == cur);
                group.get(i).setTypeface(QuoteRenderer.font(this, specs[i]));
            }
            return;
        }
        for (int i = 0; i < group.size(); i++) Ui.setChip(this, group.get(i), i == idx);
    }

    private interface StrFn { void on(String s); }

    private TextWatcher watch(StrFn f) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { f.on(s.toString()); }
        };
    }

    // ------------------------------------------------------------------ preview

    private String lastLang = "";
    private final Runnable doRefresh = this::renderPreview;

    /** Re-draws the preview a moment after the last change (typing doesn't redraw on every letter). */
    private void refresh() {
        stopPlay();
        if (!look.lang.equals(lastLang)) { lastLang = look.lang; if (fontRow != null) fillFonts(); }
        ui.removeCallbacks(doRefresh);
        ui.postDelayed(doRefresh, 90);
    }

    private QuoteRenderer.Look snapshot() {
        QuoteRenderer.Look s = new QuoteRenderer.Look();
        s.style = look.style; s.font = look.font; s.card = look.card; s.motion = look.motion; s.reveal = look.reveal;
        s.seconds = look.seconds; s.textScale = look.textScale; s.dark = look.dark; s.bw = look.bw; s.showSource = look.showSource;
        s.cardPos = look.cardPos; s.cardX = look.cardX; s.lay = look.lay;
        s.cardColor = look.cardColor; s.cardAlpha = look.cardAlpha;
        s.text = look.text; s.person = look.person; s.source = look.source; s.lang = look.lang; s.handle = look.handle;
        s.photo = look.photo; s.fx = look.fx; s.fy = look.fy; s.scene = look.scene; s.clip = look.clip;
        return s;
    }

    private void renderPreview() {
        if (!screen.equals("design") || look.text.isEmpty()) return;
        final int g = ++gen;
        final QuoteRenderer.Look s = snapshot();
        draw.execute(() -> {
            if (g != gen) return;
            try {
                QuoteRenderer r = new QuoteRenderer(this, s, 540, 960);
                Bitmap b = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888);
                boolean split = s.style == 0;
                if (split) r.layer = 1;            // background without the card…
                r.draw(new Canvas(b), 1000f);
                // …and the card as its own picture, sized for the preview
                final Bitmap cardBmp = split ? r.cardPicture(previewW / QuoteRenderer.LW) : null;
                final android.graphics.RectF box = split ? r.cardBox() : null;
                r.release();
                ui.post(() -> {
                    if (g != gen || preview == null) return;
                    preview.setImageBitmap(b);
                    if (cardBmp == null || box == null) { cardView.setVisibility(View.GONE); return; }
                    float pad = padPx();
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cardBmp.getWidth(), cardBmp.getHeight());
                    cardView.setLayoutParams(lp);
                    cardView.setImageBitmap(cardBmp);
                    cardView.setX(box.left * previewW - pad);
                    cardView.setY(box.top * (previewW * 16f / 9f) - pad);
                    cardView.setVisibility(View.VISIBLE);
                });
            } catch (Exception ignored) { }
        });
    }

    private void togglePlay() {
        if (playing != null) { stopPlay(); renderPreview(); return; }
        if (cardView != null) cardView.setVisibility(View.GONE);
        final int g = ++gen;
        final QuoteRenderer.Look s = snapshot();
        playing = draw.submit(() -> {
            QuoteRenderer r = null;
            try {
                r = new QuoteRenderer(this, s, 360, 640);
                Bitmap[] buf = {Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888), Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)};
                float d = r.duration();
                long t0 = System.nanoTime();
                int k = 0;
                while (g == gen && !Thread.currentThread().isInterrupted()) {
                    float t = (System.nanoTime() - t0) / 1e9f;
                    if (t > d) break;
                    Bitmap b = buf[k++ & 1];
                    r.draw(new Canvas(b), t);
                    ui.post(() -> { if (g == gen && preview != null) preview.setImageBitmap(b); });
                    Thread.sleep(33);
                }
            } catch (InterruptedException ignored) {
            } catch (Exception ignored) {
            } finally {
                if (r != null) r.release();
                ui.post(() -> { if (g == gen) { playing = null; renderPreview(); } });
            }
        });
    }

    private void stopPlay() {
        if (playing != null) { playing.cancel(true); playing = null; gen++; }
    }

    // ------------------------------------------------------------------ photos

    /** Saved photos of the author show at once; the online search adds more behind them. */
    private void findPhotos() {
        final QuoteSource.Quote q = quote;
        List<Photos.Photo> saved = AuthorPhotos.saved(this, q);
        if (!saved.isEmpty()) {
            photos = new ArrayList<>(saved);
            photoStatus.setText("صور " + q.person + " المحفوظة — وبيدوّر على صور تانية…");
            buildStrip();
            choosePhoto(0);
        }
        work.execute(() -> {
            List<Photos.Photo> r = Photos.forQuote(q);
            ui.post(() -> {
                if (!screen.equals("design") || quote != q) return;
                setPhotos(r, true);
            });
        });
    }

    private void searchPhotos(String s) {
        photoStatus.setText("بيدوّر على «" + s + "»…");
        final QuoteSource.Quote q = quote;
        work.execute(() -> {
            List<Photos.Photo> r = Photos.search(s, q);
            ui.post(() -> { if (screen.equals("design")) setPhotos(r, false); });
        });
    }

    /** Your uploads first, then the author's saved photos, then the new results (no photo twice). */
    private void setPhotos(List<Photos.Photo> r, boolean auto) {
        Photos.Photo chosen = photoPick >= 0 && photoPick < photos.size() ? photos.get(photoPick) : null;
        List<Photos.Photo> list = new ArrayList<>();
        HashSet<String> keys = new HashSet<>();
        for (Photos.Photo p : photos) if (p.local != null && !p.saved) list.add(p);
        boolean personSearch = !auto && !r.isEmpty() && r.get(0).person;
        for (Photos.Photo p : AuthorPhotos.saved(this, quote)) {
            if (personSearch) { if (!p.key.isEmpty()) keys.add(p.key); continue; }
            list.add(p);
            if (!p.key.isEmpty()) keys.add(p.key);
        }
        for (Photos.Photo p : r) if (p.key.isEmpty() || keys.add(p.key)) list.add(p);
        photos = list;
        photoPick = -1;
        stripToStart = true;
        if (chosen != null) {
            for (int i = 0; i < list.size(); i++) {
                Photos.Photo p = list.get(i);
                if (p == chosen || (!p.key.isEmpty() && p.key.equals(chosen.key))
                        || (p.local != null && chosen.local != null && p.local.equals(chosen.local))) { photoPick = i; break; }
            }
        }
        boolean anyPerson = false;
        for (Photos.Photo p : list) if (p.person) { anyPerson = true; break; }
        photoStatus.setText(list.isEmpty() ? "ملقتش صور. جرّب كلمة تانية أو ارفع صورة من عندك."
                : anyPerson ? "الأول صور قائل الاقتباس (اللي عليها «قائله»)، وبتتحفظ عندك لما تختارها."
                : "ملقتش صورة لقائله. اختار صورة أو دوّر باسمه.");
        buildStrip();
        if (auto && chosen == null && !list.isEmpty()) choosePhoto(0);
    }

    private android.widget.HorizontalScrollView photoScroll;
    private boolean stripToStart = true;

    private void buildStrip() {
        // right-to-left: show the strip from its start (the right side), where the upload tile and the author's photos
        // are — only when new results arrive, never when you just pick a photo (the strip stays where you left it)
        if (stripToStart && photoScroll != null) photoScroll.post(() -> photoScroll.fullScroll(View.FOCUS_RIGHT));
        stripToStart = false;
        photoStrip.removeAllViews();
        int sz = Ui.dp(this, 74), h = Ui.dp(this, 104);
        // upload
        TextView up = Ui.text(this, "＋\nرفع صورة", 12, Ui.TXT, true);
        up.setGravity(Gravity.CENTER);
        Ui.pressable(this, up, Ui.roundStroke(this, Ui.CARD2, Ui.GOLD, 12));
        up.setOnClickListener(v -> pickImage());
        photoStrip.addView(up, tileLp(sz, h));
        // none
        TextView none = Ui.text(this, "بدون\nصورة", 12, photoPick == -2 ? Ui.ON : Ui.MUTE, true);
        none.setGravity(Gravity.CENTER);
        Ui.pressable(this, none, photoPick == -2 ? Ui.round(this, Ui.GOLD, 12) : Ui.roundStroke(this, Ui.CARD2, Ui.LINE, 12));
        none.setOnClickListener(v -> {
            photoPick = -2;
            look.photo = null;
            photoCredit = "";
            uploaded = false;
            buildStrip();
            refresh();
        });
        photoStrip.addView(none, tileLp(sz, h));
        for (int i = 0; i < photos.size(); i++) {
            final int idx = i;
            Photos.Photo p = photos.get(i);
            FrameLayout f = new FrameLayout(this);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(this, Ui.CARD2, 12));
            iv.setClipToOutline(true);
            f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            if (idx == photoPick) {
                View ring = new View(this);
                android.graphics.drawable.GradientDrawable g = Ui.round(this, 0x00000000, 12);
                g.setStroke(Ui.dp(this, 3), Ui.GOLD);
                ring.setBackground(g);
                f.addView(ring, new FrameLayout.LayoutParams(-1, -1));
            }
            if (p.person) {
                TextView tag = Ui.text(this, "قائله", 9, Ui.ON, true);
                tag.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
                tag.setBackground(Ui.round(this, Ui.GOLD, 6));
                FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                tl.bottomMargin = Ui.dp(this, 5);
                f.addView(tag, tl);
            }
            f.setOnClickListener(v -> choosePhoto(idx));
            photoStrip.addView(f, tileLp(sz, h));
            loadThumb(p, iv);
        }
    }

    private LinearLayout.LayoutParams tileLp(int w, int h) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h);
        l.setMarginEnd(Ui.dp(this, 8));
        return l;
    }

    private void loadThumb(Photos.Photo p, ImageView iv) {
        thumbs.execute(() -> {
            try {
                Bitmap b = p.local != null ? Photos.loadLocal(this, p.local, 300) : Photos.load(this, p.thumb, 300);
                ui.post(() -> iv.setImageBitmap(b));
            } catch (Exception ignored) { }
        });
    }

    private void choosePhoto(int idx) {
        if (idx < 0 || idx >= photos.size()) return;
        photoPick = idx;
        buildStrip();
        Photos.Photo p = photos.get(idx);
        String k = p.local != null ? p.local.toString() : p.full;
        photoStatus.setText("بيحمّل الصورة…");
        work.execute(() -> {
            try {
                Bitmap b = full.get(k);
                if (b == null || b.isRecycled()) {
                    b = p.local != null ? Photos.loadLocal(this, p.local, 2400) : Photos.load(this, p.full, 2400);
                    if (full.size() > 4) {   // keep memory low
                        for (Bitmap o : full.values()) if (o != look.photo) o.recycle();
                        full.clear();
                    }
                    full.put(k, b);
                }
                float[] fc = Photos.focus(b);
                Bitmap fb = b;
                ui.post(() -> {
                    if (!screen.equals("design") || photoPick != idx) return;
                    look.photo = fb;
                    look.fx = fc[0];
                    look.fy = fc[1];
                    uploaded = p.local != null && !p.saved;
                    photoCredit = uploaded ? "" : p.credit;
                    // a photo of the author is kept for good, so it's there first next time
                    if (p.person && !uploaded) {
                        final QuoteSource.Quote qq = quote;
                        work.execute(() -> AuthorPhotos.remember(this, qq, p));
                    }
                    photoStatus.setText(p.person ? "صورة قائل الاقتباس." : "تمام.");
                    refresh();
                });
            } catch (Exception e) {
                ui.post(() -> photoStatus.setText("الصورة دي مش راضية تتحمّل، اختار غيرها."));
            }
        });
    }

    /** The same place-things screen as every section: words together, picture area, zoom and which part shows. */
    private void openPlace() {
        stopPlay();
        final QuoteRenderer.Look s = snapshot();
        s.lay = null;
        draw.execute(() -> {
            try {
                QuoteRenderer r = new QuoteRenderer(this, s, 720, 1280);
                Bitmap bg = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888);
                bg.eraseColor(0xFF000000);
                r.part = 1;
                r.draw(new Canvas(bg), 1000f);
                Bitmap fg = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888);
                r.part = 2;
                r.draw(new Canvas(fg), 1000f);
                final android.graphics.RectF cb = r.cardBox();
                r.release();
                ui.post(() -> LayoutEditor.show(this, "رتّب أماكن الكلام والصورة", bg, fg, 720, 1280,
                        look.lay == null ? new app.studio.Layout() : look.lay, SEC, l -> {
                            if (look.style == 0 && cb != null && (l.dx != 0 || l.dy != 0)) {
                                // the card keeps one position: moving the words moves the card itself
                                float cw = cb.width(), ch = cb.height();
                                float left = cb.left + l.dx / QuoteRenderer.LW, top = cb.top + l.dy / 1920f;
                                look.cardX = cw >= 1 ? 0.5f : clampF(left / (1 - cw), 0, 1);
                                look.cardPos = ch >= 1 ? 0.5f : clampF(top / (1 - ch), 0, 1);
                                Prefs.put(this, "q_cardX", String.valueOf(look.cardX));
                                Prefs.put(this, "q_cardPos", String.valueOf(look.cardPos));
                                l.dx = 0;
                                l.dy = 0;
                                l.save(this, SEC);
                            }
                            look.lay = l;
                            refresh();
                        }));
            } catch (Exception e) {
                ui.post(() -> toast("مقدرتش أفتح الشاشة دي دلوقتي."));
            }
        });
    }

    /** Three real clips for a scene or for words you typed (Pexels). */
    private void loadClips(String query, int page) {
        if (clipStatus == null) return;
        if (StockVideo.key(this).isEmpty()) {
            clipStatus.setText("عشان المشهد يبقى فيديو حقيقي متصوّر: حط مفتاح Pexels المجاني من ⚙ الإعدادات (pexels.com/api — دقيقة واحدة). لحد ما تحطه، المشهد بيترسم.");
            return;
        }
        clipQuery = query;
        clipPage = page;
        clipStatus.setText("بيدوّر على فيديوهات حقيقية…");
        work.execute(() -> {
            try {
                List<StockVideo.Clip> r = StockVideo.search(this, query, page);
                ui.post(() -> {
                    if (!screen.equals("design")) return;
                    clips = r;
                    clipPick = -1;
                    clipStatus.setText(r.isEmpty() ? "ملقتش فيديوهات. جرّب كلمة تانية (بالإنجليزي أحسن)." : "اختار الفيديو اللي يعجبك:");
                    buildClipStrip();
                    if (!r.isEmpty()) chooseClip(0);
                });
            } catch (Exception e) {
                ui.post(() -> { if (screen.equals("design")) clipStatus.setText(String.valueOf(e.getMessage())); });
            }
        });
    }

    private void buildClipStrip() {
        clipStrip.removeAllViews();
        int w = Ui.dp(this, 84), h = Ui.dp(this, 150);
        for (int i = 0; i < clips.size(); i++) {
            final int idx = i;
            FrameLayout f = new FrameLayout(this);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(this, Ui.CARD2, 12));
            iv.setClipToOutline(true);
            f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            if (idx == clipPick) {
                View ring = new View(this);
                android.graphics.drawable.GradientDrawable g = Ui.round(this, 0x00000000, 12);
                g.setStroke(Ui.dp(this, 3), Ui.GOLD);
                ring.setBackground(g);
                f.addView(ring, new FrameLayout.LayoutParams(-1, -1));
            }
            TextView play = Ui.text(this, "\u25B6", 16, 0xCCFFFFFF, true);
            FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
            f.addView(play, pl);
            f.setOnClickListener(v -> chooseClip(idx));
            clipStrip.addView(f, tileLp(w, h));
            String thumb = clips.get(i).thumb;
            thumbs.execute(() -> {
                try {
                    Bitmap b = Photos.load(this, thumb, 300);
                    ui.post(() -> iv.setImageBitmap(b));
                } catch (Exception ignored) { }
            });
        }
    }

    private void chooseClip(int idx) {
        if (idx < 0 || idx >= clips.size()) return;
        clipPick = idx;
        buildClipStrip();
        StockVideo.Clip cl = clips.get(idx);
        if (clipJob != null) clipJob.cancel(true);
        clipStatus.setText("بيحمّل الفيديو…");
        clipJob = work.submit(() -> {
            try {
                java.io.File f = StockVideo.download(this, cl, x -> ui.post(() -> {
                    if (clipPick == idx) clipStatus.setText("بيحمّل الفيديو… " + Math.round(x * 100) + "%");
                }));
                ui.post(() -> {
                    if (!screen.equals("design") || clipPick != idx) return;
                    look.clip = f;
                    clipCredit = "Video: " + (cl.user.isEmpty() ? "Pexels" : cl.user + " on Pexels");
                    clipStatus.setText("تمام — فيديو حقيقي" + (cl.user.isEmpty() ? "" : " من تصوير " + cl.user) + ". اضغط على المعاينة تشوفه بيتحرك.");
                    refresh();
                });
            } catch (Exception e) {
                ui.post(() -> { if (clipPick == idx) clipStatus.setText("الفيديو ده ماتحمّلش، اختار غيره."); });
            }
        });
    }

    private void pickImage() {
        Intent i;
        if (Build.VERSION.SDK_INT >= 33) {
            i = new Intent(MediaStore.ACTION_PICK_IMAGES);
        } else {
            i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
        }
        try {
            startActivityForResult(i, PICK);
        } catch (Exception e) {
            Intent g = new Intent(Intent.ACTION_GET_CONTENT);
            g.setType("image/*");
            startActivityForResult(g, PICK);
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK || res != RESULT_OK || data == null || data.getData() == null || !screen.equals("design")) return;
        Photos.Photo p = new Photos.Photo();
        p.local = data.getData();
        List<Photos.Photo> list = new ArrayList<>();
        list.add(p);
        for (Photos.Photo o : photos) if (o.local == null) list.add(o);
        photos = list;
        choosePhoto(0);
    }

    // ------------------------------------------------------------------ make

    /** The quote as a picture (the finished frame, full size), saved right away — for X and the like. */
    private void saveImage() {
        if (look.text.isEmpty()) { toast("الاقتباس فاضي."); return; }
        stopPlay();
        final QuoteRenderer.Look s = snapshot();
        toast("بيحفظ الصورة…");
        work.execute(() -> {
            Bitmap b = null;
            try {
                QuoteRenderer r = new QuoteRenderer(this, s, 1080, 1920);
                b = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888);
                r.draw(new Canvas(b), 1000f);   // the finished frame: everything shown
                r.release();
                final Bitmap shot = b;
                final Uri u = Snap.store(this, b, "Quotes");
                ui.post(() -> {
                    if (u == null) { toast("ماقدرتش أحفظ الصورة."); return; }
                    showSavedImage(shot, u, s);
                });
            } catch (Throwable e) {
                if (b != null) b.recycle();
                ui.post(() -> toast("ماقدرتش أحفظ الصورة."));
            }
        });
    }

    /** The saved picture, with "copy the quote" (the words and, under them, who said them — nothing else). */
    private void showSavedImage(Bitmap shot, Uri u, QuoteRenderer.Look s) {
        String plain = plainQuote(s.text, s.person);
        LinearLayout box = Ui.col(this);
        int p = Ui.dp(this, 18);
        box.setPadding(p, p, p, Ui.dp(this, 6));
        box.addView(Ui.text(this, "اتحفظت في Pictures/Studio/Quotes ✓", 15, Ui.TXT, true));
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(shot);
        iv.setAdjustViewBounds(true);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Ui.dp(this, 180), Ui.dp(this, 320));
        il.gravity = Gravity.CENTER_HORIZONTAL;
        il.topMargin = Ui.dp(this, 12);
        box.addView(iv, il);
        TextView words = Ui.text(this, plain, 14, Ui.MUTE, false);
        words.setTextIsSelectable(true);
        box.addView(words);
        Ui.margins(this, words, 0, 12, 0, 0);
        TextView copy = Ui.button(this, "نسخ الاقتباس", true, v -> {
            ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                    .setPrimaryClip(android.content.ClipData.newPlainText("quote", plain));
            toast("اتنسخ الاقتباس");
        });
        box.addView(copy);
        Ui.margins(this, copy, 0, 14, 0, 0);
        TextView x = Ui.button(this, "نشر على X", false, v -> Snap.toX(this, u, plain));
        box.addView(x);
        Ui.margins(this, x, 0, 8, 0, 0);
        Fonts.follow(box);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        AlertDialog d = new AlertDialog.Builder(this, Skin.dialog())
                .setView(sv).setPositiveButton("تمام", null).create();
        d.setOnDismissListener(x0 -> shot.recycle());
        d.show();
    }

    private void make() {
        if (look.text.isEmpty()) { toast("الاقتباس فاضي."); return; }
        stopPlay();
        final QuoteRenderer.Look s = snapshot();
        final QuoteSource.Quote q = new QuoteSource.Quote();
        q.text = s.text; q.person = s.person; q.source = s.source; q.lang = s.lang;
        q.personEn = quote.personEn; q.cat = quote.cat; q.title = quote.text.equals(s.text) ? quote.title : ""; q.tags = quote.tags;

        LinearLayout box = Ui.col(this);
        box.setPadding(Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 24), Ui.dp(this, 8));
        TextView t = Ui.text(this, "بيعمل الفيديو…", 15, Ui.TXT, true);
        box.addView(t);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.GOLD));
        box.addView(bar);
        Ui.margins(this, bar, 0, 14, 0, 6);
        AlertDialog d = new AlertDialog.Builder(this, Skin.dialog())
                .setView(box).setCancelable(false).create();
        final Future<?>[] job = new Future<?>[1];
        d.setButton(AlertDialog.BUTTON_NEGATIVE, "إلغاء", (x, y) -> { if (job[0] != null) job[0].cancel(true); });
        d.show();
        long t0 = System.currentTimeMillis();
        job[0] = work.submit(() -> {
            try {
                Uri u = QuoteVideo.make(this, s, f -> ui.post(() -> bar.setProgress(Math.round(f * 1000))));
                long secs = (System.currentTimeMillis() - t0) / 1000;
                String title = QuoteSource.title(q);
                String desc = QuoteSource.description(q) + (s.style == 5 ? (s.clip != null && !clipCredit.isEmpty() ? "\n\n" + clipCredit : "")
                        : photoCredit.isEmpty() ? "" : "\n\nPhoto: " + photoCredit);
                Prefs.setLast(this, SEC, System.currentTimeMillis());
                addHistory(q, u, title, desc);
                seen.add(QuoteSource.norm(q.text));
                ui.post(() -> {
                    d.dismiss();
                    toast("اتعمل في " + Math.max(1, secs) + " ثانية — محفوظ في Movies/Studio/Quotes");
                    done(u, title, desc, plainQuote(q.text, q.person));
                });
            } catch (Exception e) {
                ui.post(() -> {
                    d.dismiss();
                    if (!(e instanceof InterruptedException)) toast("ماتعملش: " + e.getMessage());
                });
            }
        });
    }

    /** The finished video: plays silently on a loop, with share and copy. */
    /** What goes with a picture on X: the quote and, under it, who said it — nothing else. */
    static String plainQuote(String text, String person) {
        String t = text == null ? "" : text.trim();
        return t + (person == null || person.trim().isEmpty() ? "" : "\n\n— " + person.trim());
    }

    private void done(Uri u, String title, String desc, String quote) {
        LinearLayout box = Ui.col(this);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 4));
        VideoView vv = new VideoView(this);
        int w = Ui.dp(this, 210);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(w, Math.round(w * 16f / 9f));
        vl.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(vv, vl);
        vv.setVideoURI(u);
        vv.setOnPreparedListener(mp -> { mp.setLooping(true); mp.setVolume(0, 0); vv.start(); });
        vv.setOnErrorListener((mp, a, b) -> true);
        TextView tt = Ui.text(this, title, 13, Ui.TXT, true);
        box.addView(tt);
        Ui.margins(this, tt, 0, 12, 0, 0);
        // copy each one on its own, to paste into its own box on YouTube
        LinearLayout cr = Ui.row(this);
        cr.addView(Ui.button(this, "نسخ العنوان", false, v -> copy(title, "اتنسخ العنوان")), Ui.weight(1));
        TextView cd = Ui.button(this, "نسخ الوصف", false, v -> copy(desc, "اتنسخ الوصف"));
        LinearLayout.LayoutParams cl = Ui.weight(1);
        cl.setMarginStart(Ui.dp(this, 8));
        cr.addView(cd, cl);
        box.addView(cr);
        Ui.margins(this, cr, 0, 10, 0, 4);
        // a picture of the finished quote, e.g. for X
        TextView pic = Ui.button(this, "\uD83D\uDDBC  حفظ صورة (لـ X)", false, v -> Snap.open(this, u, "Quotes", quote, true));
        box.addView(pic);
        Ui.margins(this, pic, 0, 0, 0, 4);

        AlertDialog d = new AlertDialog.Builder(this, Skin.dialog())
                .setView(box)
                .setPositiveButton("مشاركة", (x, y) -> share(u, title, desc))
                .setNegativeButton("تمام", null)
                .create();
        d.show();
    }

    private void copy(String s, String msg) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("quote", s));
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void share(Uri u, String title, String desc) {
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("video/mp4");
        s.putExtra(Intent.EXTRA_STREAM, u);
        s.putExtra(Intent.EXTRA_SUBJECT, title);
        s.putExtra(Intent.EXTRA_TITLE, title);
        s.putExtra(Intent.EXTRA_TEXT, desc);
        s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(s, "شارك الفيديو"));
    }

}
