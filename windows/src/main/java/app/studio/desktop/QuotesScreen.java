package app.studio.desktop;

import org.json.JSONArray;
import org.json.JSONObject;

import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.TransferHandler;
import javax.swing.border.EmptyBorder;
import javax.swing.text.JTextComponent;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.ComponentOrientation;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.FontMetrics;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/** The Quotes section: pick a quote (Arabic or English), design it, make the video — as on the phone. */
final class QuotesScreen implements Main.Screen {
    private static final String SEC = "quotes";

    private final ExecutorService work = Executors.newSingleThreadExecutor(daemon("quotes-work"));    // network + heavy work
    private final ExecutorService draw = Executors.newSingleThreadExecutor(daemon("quotes-draw"));    // previews
    private final ExecutorService thumbs = Executors.newFixedThreadPool(3, daemon("quotes-thumbs"));
    private final JPanel root = new JPanel(new BorderLayout());
    private String screen = "list";
    private final Map<String, Integer> scrollAt = new HashMap<>();   // every screen comes back where you left it
    private JScrollPane scroller;

    // list screen
    private String lang, cat = "writers";
    private final HashSet<String> seen = new HashSet<>();
    private List<QuoteSource.Quote> shown = new ArrayList<>();
    private Ui.Col results;
    private JTextArea status;
    private JTextComponent searchF;

    // design screen
    private QuoteSource.Quote quote;
    private final QuoteRenderer.Look look = new QuoteRenderer.Look();
    private Preview preview;
    private JPanel photoStrip;
    private JTextArea photoStatus;
    private List<Photos.Photo> photos = new ArrayList<>();
    private int photoPick = -1;
    private String photoCredit = "";
    private final Map<String, BufferedImage> full = new HashMap<>();
    private final AtomicInteger gen = new AtomicInteger();   // preview generation: older renders are dropped
    private Future<?> playing;
    private final List<Ui.Pill> styleChips = new ArrayList<>(), fontChips = new ArrayList<>(), cardChips = new ArrayList<>(),
            motionChips = new ArrayList<>(), revealChips = new ArrayList<>(), sceneChips = new ArrayList<>();
    private Ui.Pill bwChip, srcChip;
    private JPanel fontRow;
    private JComponent cardBox, sceneBox;
    private JPanel clipStrip;
    private JTextArea clipStatus;
    private List<StockVideo.Clip> clips = new ArrayList<>();
    private int clipPick = -1, clipPage = 1;
    private String clipQuery = "", clipCredit = "";
    private Future<?> clipJob;
    private final Timer refreshTimer = new Timer(90, e -> renderPreview());
    private String lastLang = "";
    private boolean renewing;

    QuotesScreen() {
        root.setBackground(Ui.c(Ui.BG));
        root.setComponentOrientation(Ui.RTL);
        refreshTimer.setRepeats(false);
        lang = Store.s("q_lang", "ar");
        loadSeen();
        showList();
        if (Wikiquote.due()) renew(null, true);   // once a week, only while you are here
    }

    private static java.util.concurrent.ThreadFactory daemon(String name) {
        return r -> { Thread t = new Thread(r, name); t.setDaemon(true); return t; };
    }

    @Override public JComponent view() { return root; }

    @Override public boolean back() {
        if (screen.equals("design") || screen.equals("history")) { stopPlay(); showList(); return true; }
        return false;
    }

    @Override public void hidden() {
        stopPlay();
        work.shutdownNow();
        draw.shutdownNow();
        thumbs.shutdownNow();
    }

    private static void ui(Runnable r) { SwingUtilities.invokeLater(r); }

    private void toast(String s) { Ui.toast(root, s); }

    private boolean ar() { return lang.equals("ar"); }

    // ================================================================== shared bits

    /** The top of every screen: back, title, then history / settings and the three steps (as in every section). */
    private Ui.Col page(String title) {
        Ui.Col col = Ui.col();
        Ui.Pill back = Ui.chip("رجوع", false, Main::back);
        col.put(Ui.row(Ui.text(title, 24, Ui.TXT, true), back), 0);
        int step = screen.equals("list") ? 1 : screen.equals("design") ? 2 : 0;
        List<java.awt.Component> acts = new ArrayList<>();
        if (!screen.equals("history")) acts.add(Ui.chip("السجل", false, this::showHistory));
        acts.add(Ui.chip("الإعدادات", false, this::showSettings));
        col.put(Ui.line(8, acts.toArray(new java.awt.Component[0])), 10);
        if (step > 0) col.put(new StepsBar(step), 12);
        return col;
    }

    /** Puts a screen in place, scrolled to where it was the last time. */
    private void setPage(JComponent content, JScrollPane sp) {
        if (scroller != null) scrollAt.put(prevScreen, scroller.getVerticalScrollBar().getValue());
        scroller = sp;
        prevScreen = screen;
        root.removeAll();
        root.add(content, BorderLayout.CENTER);
        root.revalidate();
        root.repaint();
        Integer at = scrollAt.get(screen);
        if (sp != null && at != null) SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> sp.getVerticalScrollBar().setValue(at)));
    }

    private String prevScreen = "list";

    private JComponent section(Ui.Col col, String s) {
        JComponent t = Ui.text(s, 14.5f, Ui.GOLD, true);
        col.put(t, 22);
        return t;
    }

    // ================================================================== list screen

    private void showList() {
        screen = "list";
        Ui.Col col = page("اقتباسات");
        col.maxWidth = 920;
        col.setBorder(new EmptyBorder(22, 28, 60, 28));

        Ui.Pill a = Ui.chip("عربي", ar(), null), e = Ui.chip("English", !ar(), null);
        a.action = () -> setLang("ar", a, e);
        e.action = () -> setLang("en", a, e);
        col.put(Ui.line(8, a, e), 8);

        section(col, "النوع");
        JPanel cats = Ui.wrap(8, 8);
        List<Ui.Pill> cc = new ArrayList<>();
        for (int i = 0; i < QuoteSource.CATS.length; i++) {
            String code = QuoteSource.CATS[i];
            Ui.Pill t = Ui.chip(QuoteSource.CAT_AR[i], code.equals(cat), null);
            t.action = () -> {
                cat = code;
                for (int k = 0; k < cc.size(); k++) cc.get(k).setOn(QuoteSource.CATS[k].equals(cat));
                searchF.setText("");
                next(false);
            };
            cc.add(t);
            cats.add(t);
        }
        col.put(cats, 0);

        searchF = Ui.field("شخص أو موضوع… (دوستويفسكي، الصبر، Seneca)", 1);
        ((javax.swing.JTextField) searchF).addActionListener(ev -> next(false));
        col.put(Ui.row(searchF, Ui.button("بحث", true, () -> next(false))), 16);

        status = Ui.para("", 13, Ui.MUTE, false);
        col.put(status, 8);
        results = Ui.col();
        col.put(results, 0);

        JPanel more = new JPanel(new java.awt.GridLayout(1, 2, 10, 0));
        more.setOpaque(false);
        more.setComponentOrientation(Ui.RTL);
        more.add(Ui.button("غيرهم", false, () -> next(false)));
        more.add(Ui.button("جديد بالذكاء", false, () -> next(true)));
        col.put(more, 12);

        // renew from Wikiquote
        section(col, "تجديد المكتبة");
        col.put(Ui.para(libInfo(), 13, Ui.MUTE, false), 4);
        JTextComponent addW = Ui.field("أضف كاتب… (مثلاً: Haruki Murakami)", 1);
        Ui.autoDirection(addW);
        Runnable add = () -> {
            String w = addW.getText().trim();
            if (w.length() < 3) { toast("اكتب اسم الكاتب."); return; }
            Wikiquote.addWriter(w);
            addW.setText("");
            renew(w, false);
        };
        ((javax.swing.JTextField) addW).addActionListener(ev -> add.run());
        col.put(Ui.row(addW, Ui.button("أضف", false, add)), 8);
        col.put(Ui.line(0, Ui.button("جدّد المكتبة من ويكي الاقتباس", false, () -> renew(null, false))), 8);

        // your own quote
        section(col, "أو اكتب اقتباسك");
        Ui.Col own = Ui.col();
        JTextComponent qf = Ui.field("الاقتباس", 3);
        JTextComponent pf = Ui.field("قائله", 1);
        Ui.autoDirection(qf);
        Ui.autoDirection(pf);
        own.put(qf, 0);
        own.put(pf, 8);
        own.put(Ui.line(0, Ui.button("صمّم الفيديو", true, () -> {
            String q = qf.getText().trim();
            if (q.length() < 4) { toast("اكتب الاقتباس الأول."); return; }
            QuoteSource.Quote x = new QuoteSource.Quote();
            x.text = q;
            x.person = pf.getText().trim();
            x.lang = Photos.arabic(q) ? "ar" : "en";
            x.personEn = Photos.arabic(x.person) ? "" : x.person;
            showDesign(x);
        })), 10);
        col.put(Ui.card(own), 0);

        JScrollPane sp = Ui.scroll(col);
        setPage(sp, sp);
        if (shown.isEmpty() || !shown.get(0).lang.equals(lang)) next(false);
        else render(shown);
    }

    private String libInfo() {
        int n = Wikiquote.saved("ar").size() + Wikiquote.saved("en").size();
        long t = Store.l("wq_time", 0);
        return "المكتبة بتتجدد لوحدها مرة في الأسبوع من ويكي الاقتباس (مجاني ومن غير Gemini)، وبتحفظ صورة كل كاتب جديد. "
                + (n > 0 ? "جه منه لحد دلوقتي " + n + " اقتباس" + (t > 0 ? "، " + Ui.ago(t).replace("آخر فيديو: ", "آخر تجديد ") : "") + "." : "");
    }

    /** Brings new writers' quotes (and their photos) from Wikiquote. `quiet` = the weekly one, no messages. */
    private void renew(String writer, boolean quiet) {
        if (renewing) return;
        renewing = true;
        if (!quiet && status != null) Ui.setPara(status, writer == null ? "بيجيب اقتباسات جديدة من ويكي الاقتباس…" : "بيجيب اقتباسات " + writer + "…");
        Thread th = new Thread(() -> {
            int n = Wikiquote.refresh(writer);
            // keep a portrait of each writer in the app, so it's always there
            if (writer != null) AuthorPhotos.prefetch(Photos.arabic(writer) ? writer : "", Photos.arabic(writer) ? "" : writer);
            else {
                int k = 0;
                for (String[] w : Wikiquote.writers()) {
                    QuoteSource.Quote q = new QuoteSource.Quote();
                    q.person = w[0]; q.personEn = w[1];
                    if (AuthorPhotos.has(q)) continue;
                    AuthorPhotos.prefetch(w[0], w[1]);
                    if (++k >= 8) break;   // a few each time, so it stays quick
                }
            }
            ui(() -> {
                renewing = false;
                if (!screen.equals("list")) return;
                if (!quiet || n > 0) {
                    Ui.setPara(status, n > 0 ? "جه " + n + " اقتباس جديد في المكتبة." : "مجاش جديد دلوقتي (أو مفيش إنترنت).");
                    if (n > 0) { seenReset(); next(false); }
                }
            });
        }, "wikiquote");
        th.setDaemon(true);
        th.start();
    }

    private void setLang(String l, Ui.Pill a, Ui.Pill e) {
        if (l.equals(lang)) return;
        lang = l;
        Store.put("q_lang", l);
        a.setOn(ar());
        e.setOn(!ar());
        next(false);
    }

    /** Next 3: from the library when it has them (instant), otherwise — or when asked — from Gemini. */
    private void next(boolean ai) {
        String words = searchF == null ? "" : searchF.getText().trim();
        if (!ai) {
            List<QuoteSource.Quote> lib = QuoteSource.fromLibrary(lang, cat, words, seen);
            if (lib.size() >= (words.isEmpty() ? 3 : 1)) {
                Ui.setPara(status, "من المكتبة الجاهزة — فوري ومن غير ما يصرف من حصة Gemini.");
                show(lib);
                return;
            }
        }
        if (Store.key(SEC).isEmpty()) {
            Ui.setPara(status, "المكتبة خلصت للاختيار ده. حط مفتاح Gemini لقسم الاقتباسات (الشاشة الرئيسية ← مفاتيح API) عشان تجيب جديد.");
            if (!ai) {   // start over: shown ones can come back
                seenReset();
                List<QuoteSource.Quote> lib = QuoteSource.fromLibrary(lang, cat, words, seen);
                if (!lib.isEmpty()) show(lib);
            }
            return;
        }
        Ui.setPara(status, "بيجيب 3 اقتباسات جديدة…");
        final String l = lang, c = cat;
        final HashSet<String> avoid = new HashSet<>(seen);
        work.execute(() -> {
            try {
                List<QuoteSource.Quote> r = QuoteSource.fromGemini(l, c, words, avoid);
                ui(() -> {
                    if (!screen.equals("list")) return;
                    Ui.setPara(status, "اقتباسات جديدة من Gemini — راجع اسم القائل قبل النشر.");
                    show(r);
                });
            } catch (Exception ex) {
                ui(() -> { if (screen.equals("list")) Ui.setPara(status, String.valueOf(ex.getMessage())); });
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
        results.removeAll();
        for (QuoteSource.Quote q : list) {
            boolean qa = q.lang.equals("ar");
            Ui.Col c = Ui.col();
            JTextArea t = Ui.para(q.text, qa ? 19 : 17, Ui.TXT, false);
            t.setFont(Gfx.font(qa ? "NotoNaskhArabic.ttf:600" : "Lora.ttf:500", qa ? 21 : 18));
            t.setComponentOrientation(qa ? Ui.RTL : ComponentOrientation.LEFT_TO_RIGHT);
            c.put(t, 0);
            JTextArea p = Ui.para(q.person + (q.source.isEmpty() ? "" : " — " + q.source), 13.5f, Ui.GOLD, true);
            p.setComponentOrientation(qa ? Ui.RTL : ComponentOrientation.LEFT_TO_RIGHT);
            c.put(p, 8);
            Ui.Round card = Ui.card(c);
            clickable(card, () -> showDesign(q), t, p);
            results.put(card, 10);
        }
        results.revalidate();
        results.repaint();
    }

    /** A whole card is one button (its text too). */
    private static void clickable(Ui.Round card, Runnable r, JComponent... inner) {
        MouseAdapter m = new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) r.run(); }
            @Override public void mouseEntered(MouseEvent e) { card.bg = 0xFF1C1C25; card.repaint(); }
            @Override public void mouseExited(MouseEvent e) { card.bg = Ui.CARD; card.repaint(); }
        };
        card.addMouseListener(m);
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        for (JComponent j : inner) { j.addMouseListener(m); j.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)); }
    }

    // ------------------------------------------------------------------ history

    private JSONArray hist() {
        try { return new JSONArray(Store.s("q_hist", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private void loadSeen() {
        JSONArray h = hist();
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (o != null && o.optJSONObject("q") != null) seen.add(QuoteSource.norm(o.optJSONObject("q").optString("t")));
        }
    }

    private void addHistory(QuoteSource.Quote q, File f, String title, String desc) {
        try {
            JSONArray h = hist(), out = new JSONArray();
            out.put(new JSONObject().put("q", q.json()).put("f", f.getAbsolutePath()).put("time", System.currentTimeMillis())
                    .put("title", title).put("desc", desc));
            for (int i = 0; i < h.length() && out.length() < 30; i++) out.put(h.get(i));
            Store.put("q_hist", out.toString());
        } catch (Exception ignored) { }
    }

    /** This section's settings: the channel name on the videos, the Gemini key for new quotes, the Pexels key. */
    private void showSettings() {
        Ui.Col body = Ui.col();
        body.put(Ui.text("اسم القناة على الفيديو (اختياري)", 13.5f, Ui.MUTE, false), 0);
        JTextComponent h = Ui.field("مثلاً: KNOWLEDGE BNK", 1);
        h.setText(Store.s("q_handle", ""));
        body.put(h, 4);
        body.put(Ui.text("مفتاح Gemini (لزرار «جديد بالذكاء» بس)", 13.5f, Ui.MUTE, false), 14);
        JTextComponent k = Ui.field("AIza…", 1);
        k.setText(Store.key(SEC));
        k.setComponentOrientation(ComponentOrientation.LEFT_TO_RIGHT);
        body.put(k, 4);
        body.put(Ui.text("مفتاح Pexels (للمشاهد الحقيقية — مجاني من pexels.com/api)", 13.5f, Ui.MUTE, false), 14);
        JTextComponent px = Ui.field("مفتاح Pexels", 1);
        px.setText(StockVideo.key());
        px.setComponentOrientation(ComponentOrientation.LEFT_TO_RIGHT);
        body.put(px, 4);
        JDialog[] d = new JDialog[1];
        body.put(Ui.buttons(
                Ui.button("حفظ", true, () -> {
                    Store.put("q_handle", h.getText());
                    Store.setKey(SEC, k.getText());
                    Store.put("pexels", px.getText());
                    d[0].dispose();
                    if (screen.equals("design") && look.style == 5 && clips.isEmpty()) loadClips(StockVideo.SCENE_QUERY[look.scene], 1);
                    look.handle = Store.s("q_handle", "");
                    if (screen.equals("design")) refresh();
                    toast("اتحفظ");
                }),
                Ui.button("إلغاء", false, () -> d[0].dispose())), 4);
        d[0] = Ui.dialog(root, "إعدادات الاقتباسات", body, 480);
        d[0].setVisible(true);
    }

    /** The videos made in this section, on their own screen. */
    private void showHistory() {
        stopPlay();
        screen = "history";
        Ui.Col col = page("سجل الاقتباسات");
        col.maxWidth = 920;
        col.setBorder(new EmptyBorder(22, 28, 60, 28));
        JSONArray h = hist();
        if (h.length() == 0) {
            col.put(Ui.text("لسه معملتش فيديوهات هنا.", 15, Ui.MUTE, false), 20);
        } else {
            for (int i = 0; i < h.length(); i++) {
                JSONObject o = h.optJSONObject(i);
                if (o == null) continue;
                QuoteSource.Quote q = QuoteSource.Quote.from(o.optJSONObject("q") == null ? new JSONObject() : o.optJSONObject("q"));
                Ui.Col r = Ui.col();
                JTextArea t = Ui.para(q.text.length() > 160 ? q.text.substring(0, 160) + "…" : q.text, 14.5f, Ui.TXT, false);
                r.put(t, 0);
                r.put(Ui.text(q.person + "  ·  " + Ui.ago(o.optLong("time")).replace("آخر فيديو: ", ""), 12.5f, Ui.MUTE, false), 2);
                String path = o.optString("f"), title = o.optString("title"), desc = o.optString("desc");
                Ui.Pill again = Ui.chip("اعمله تاني", false, () -> showDesign(q));
                Ui.Round card = new Ui.Round(new BorderLayout(12, 0), Ui.CARD, 0, 14);
                card.setBorder(new EmptyBorder(10, 14, 10, 14));
                card.add(r, BorderLayout.CENTER);
                JPanel side = new JPanel(new BorderLayout());
                side.setOpaque(false);
                side.add(again, BorderLayout.CENTER);
                card.add(side, BorderLayout.LINE_END);
                clickable(card, () -> {
                    File f = new File(path);
                    if (path.isEmpty() || !f.isFile()) toast("الفيديو ده مش موجود في الفولدر (اتنقل أو اتمسح).");
                    else done(f, title, desc);
                }, t);
                col.put(card, 8);
            }
            col.put(Ui.para("اضغط على فيديو عشان تشغّله أو تنسخ عنوانه ووصفه، أو «اعمله تاني» عشان تعمله بشكل جديد.", 12.5f, Ui.MUTE, false), 8);
        }
        JScrollPane sp = Ui.scroll(col);
        setPage(sp, sp);
    }

    // ================================================================== design screen

    private void showDesign(QuoteSource.Quote q) {
        stopPlay();
        screen = "design";
        quote = q;
        look.text = q.text;
        look.person = q.person;
        look.source = q.source;
        look.lang = q.lang;
        look.handle = Store.s("q_handle", "");
        look.style = parse(Store.s("q_style", "0"));
        look.card = parse(Store.s("q_card", "0"));
        look.scene = parse(Store.s("q_scene", "0"));
        look.font = -1;
        look.photo = null;
        look.bw = look.style == 1;
        look.clip = null;
        photos = new ArrayList<>();
        photoPick = -1;
        photoCredit = "";
        full.clear();
        styleChips.clear(); fontChips.clear(); cardChips.clear(); motionChips.clear(); revealChips.clear(); sceneChips.clear();
        clips = new ArrayList<>();
        clipPick = -1;
        clipCredit = "";

        Ui.Col col = page("التصميم");
        col.setBorder(new EmptyBorder(22, 28, 60, 24));

        // the words
        section(col, "النص");
        JTextComponent tf = Ui.field("الاقتباس", 3);
        tf.setText(q.text);
        tf.setComponentOrientation(q.lang.equals("ar") ? Ui.RTL : ComponentOrientation.LEFT_TO_RIGHT);
        Ui.autoDirection(tf);
        col.put(tf, 0);
        JTextComponent pf = Ui.field("قائله", 1);
        pf.setText(q.person);
        Ui.autoDirection(pf);
        col.put(pf, 8);
        JTextComponent sf = Ui.field("المصدر (كتاب، رواية…) — اختياري", 1);
        sf.setText(q.source);
        Ui.autoDirection(sf);
        col.put(sf, 8);
        Ui.onChange(tf, s -> { look.text = s.trim(); look.lang = Photos.arabic(s) ? "ar" : "en"; refresh(); });
        Ui.onChange(pf, s -> { look.person = s.trim(); refresh(); });
        Ui.onChange(sf, s -> { look.source = s.trim(); refresh(); });

        // style
        section(col, "الشكل");
        JPanel st = Ui.wrap(8, 8);
        for (int i = 0; i < QuoteRenderer.STYLE_NAMES.length; i++) {
            final int idx = i;
            Ui.Pill t = Ui.chip(QuoteRenderer.STYLE_NAMES[i], look.style == i, () -> {
                look.style = idx;
                look.bw = idx == 1;
                Store.put("q_style", String.valueOf(idx));
                bwChip.setOn(look.bw);
                look.font = -1;
                pick(styleChips, idx);
                pick(fontChips, -1);
                cardBox.setVisible(idx == 0);
                sceneBox.setVisible(idx == 5);
                col.revalidate();
                if (idx == 5 && clips.isEmpty()) loadClips(StockVideo.SCENE_QUERY[look.scene], 1);
                refresh();
            });
            styleChips.add(t);
            st.add(t);
        }
        col.put(st, 0);

        // card colour
        Ui.Col cb = Ui.col();
        cb.put(Ui.text("لون البطاقة", 13, Ui.MUTE, false), 10);
        JPanel cr = Ui.wrap(8, 8);
        for (int i = 0; i < QuoteRenderer.CARD_NAMES.length; i++) {
            final int idx = i;
            Ui.Pill t = Ui.chip(QuoteRenderer.CARD_NAMES[i], look.card == i, () -> {
                look.card = idx;
                Store.put("q_card", String.valueOf(idx));
                pick(cardChips, idx);
                refresh();
            });
            cardChips.add(t);
            cr.add(t);
        }
        cb.put(cr, 6);
        cardBox = cb;
        cardBox.setVisible(look.style == 0);
        col.put(cb, 0);

        // moving scenes (style "مشاهد متحركة")
        Ui.Col sb = Ui.col();
        sb.put(Ui.text("المشهد (بيتحرك في الفيديو — الصورة مش بتستخدم معاه)", 13, Ui.MUTE, false), 10);
        JPanel sr = Ui.wrap(8, 8);
        for (int i = 0; i < Scene.NAMES.length; i++) {
            final int idx = i;
            Ui.Pill t = Ui.chip(Scene.NAMES[i], look.scene == i, () -> {
                look.scene = idx;
                Store.put("q_scene", String.valueOf(idx));
                pick(sceneChips, idx);
                loadClips(StockVideo.SCENE_QUERY[idx], 1);
                refresh();
            });
            sceneChips.add(t);
            sr.add(t);
        }
        sb.put(sr, 6);
        // real filmed versions of the scene (Pexels): three at a time
        clipStatus = Ui.para("", 13, Ui.MUTE, false);
        sb.put(clipStatus, 10);
        clipStrip = Ui.wrap(10, 10);
        sb.put(clipStrip, 8);
        JTextComponent cq = Ui.field("دوّر على فيديو خلفية… (snow, rain, sea)", 1);
        Runnable cSearch = () -> { String s = cq.getText().trim(); if (!s.isEmpty()) loadClips(s, 1); };
        ((javax.swing.JTextField) cq).addActionListener(ev -> cSearch.run());
        sb.put(Ui.row(cq, Ui.line(8, Ui.button("بحث", false, cSearch),
                Ui.button("غيرهم", false, () -> loadClips(clipQuery.isEmpty() ? StockVideo.SCENE_QUERY[look.scene] : clipQuery, clipPage + 1)))), 8);
        sceneBox = sb;
        sceneBox.setVisible(look.style == 5);
        col.put(sb, 0);

        // photo
        section(col, "الصورة");
        photoStatus = Ui.para("بيدوّر على صورة " + (q.person.isEmpty() ? "مناسبة" : q.person) + "…", 13, Ui.MUTE, false);
        col.put(photoStatus, 0);
        photoStrip = Ui.wrap(10, 10);
        col.put(photoStrip, 10);
        JTextComponent pq = Ui.field("دوّر على صورة… (اسم، مكان، لوحة)", 1);
        Ui.autoDirection(pq);
        Runnable doSearch = () -> { String s = pq.getText().trim(); if (!s.isEmpty()) searchPhotos(s); };
        ((javax.swing.JTextField) pq).addActionListener(ev -> doSearch.run());
        col.put(Ui.row(pq, Ui.line(8, Ui.button("بحث", false, doSearch), Ui.button("ارفع صورة من الكمبيوتر", false, this::pickImage))), 10);
        bwChip = Ui.chip("أبيض وأسود", look.bw, () -> { look.bw = !look.bw; bwChip.setOn(look.bw); refresh(); });
        col.put(Ui.line(0, bwChip), 10);
        col.put(Ui.slider("التعتيم", 100, Math.round(look.dark * 100), v -> { look.dark = v / 100f; refresh(); }), 6);

        // font
        section(col, "الخط");
        fontRow = Ui.wrap(8, 8);
        col.put(fontRow, 0);
        fillFonts();
        col.put(Ui.slider("حجم النص", 60, Math.round((look.textScale - 0.7f) * 100), v -> { look.textScale = 0.7f + v / 100f; refresh(); }), 6);
        srcChip = Ui.chip("اكتب المصدر", look.showSource, () -> { look.showSource = !look.showSource; srcChip.setOn(look.showSource); refresh(); });
        col.put(Ui.line(0, srcChip), 6);

        // motion
        section(col, "الحركة");
        JPanel mr = Ui.wrap(8, 8);
        String[] mn = {"زووم هادي للداخل", "زووم للخارج", "ثابتة"};
        for (int i = 0; i < mn.length; i++) {
            final int idx = i;
            Ui.Pill t = Ui.chip(mn[i], look.motion == i, () -> { look.motion = idx; pick(motionChips, idx); refresh(); });
            motionChips.add(t);
            mr.add(t);
        }
        col.put(mr, 0);
        JPanel rr = Ui.wrap(8, 8);
        String[] rn = {"النص سطر سطر", "النص مرة واحدة", "ظاهر من الأول"};
        for (int i = 0; i < rn.length; i++) {
            final int idx = i;
            Ui.Pill t = Ui.chip(rn[i], look.reveal == i, () -> { look.reveal = idx; pick(revealChips, idx); refresh(); });
            revealChips.add(t);
            rr.add(t);
        }
        col.put(rr, 8);
        Ui.Label dl = Ui.text(durLabel(), 13, Ui.MUTE, false);
        col.put(Ui.slider("المدة", 16, look.seconds == 0 ? 0 : look.seconds - 4, v -> {
            look.seconds = v == 0 ? 0 : v + 4;
            dl.setText(durLabel());
            refresh();
        }), 6);
        col.put(dl, 0);

        // channel name
        section(col, "اسم القناة على الفيديو (اختياري)");
        JTextComponent hf = Ui.field("مثلاً: KNOWLEDGE BNK", 1);
        hf.setText(look.handle);
        hf.setComponentOrientation(ComponentOrientation.LEFT_TO_RIGHT);
        Ui.onChange(hf, s -> { look.handle = s.trim(); Store.put("q_handle", s); refresh(); });
        col.put(hf, 0);

        // the preview and the button stay in view on the left, the choices scroll on the right
        JScrollPane sp = Ui.scroll(col);
        JPanel side = new JPanel(new BorderLayout());
        side.setBackground(Ui.c(0xFF09090C));
        side.setBorder(new EmptyBorder(22, 22, 22, 22));
        preview = new Preview();
        preview.setPreferredSize(new Dimension(360, 640));
        side.add(preview, BorderLayout.CENTER);
        Ui.Col under = Ui.col();
        JTextArea ph = Ui.para("المعاينة هي نفس الفيديو بالظبط (آخر لقطة فيه). اضغط عليها عشان تشوف الحركة.", 12, Ui.MUTE, false);
        under.put(ph, 10);
        Ui.Pill make = Ui.button("اعمل الفيديو", true, this::make);
        make.setLabelFont(Ui.font(true, 17));
        JPanel mk = new JPanel(new BorderLayout());
        mk.setOpaque(false);
        mk.add(make);
        mk.setPreferredSize(new Dimension(360, 48));
        under.put(mk, 12);
        side.add(under, BorderLayout.SOUTH);
        JPanel whole = new JPanel(new BorderLayout());
        whole.setOpaque(false);
        whole.setComponentOrientation(Ui.RTL);
        whole.add(sp, BorderLayout.CENTER);
        whole.add(side, BorderLayout.LINE_END);
        acceptDrops(whole);
        setPage(whole, sp);

        lastLang = look.lang;
        refresh();
        buildStrip();
        findPhotos();
        if (look.style == 5) loadClips(StockVideo.SCENE_QUERY[look.scene], 1);
    }

    private static int parse(String s) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; } }

    private String durLabel() {
        return look.seconds == 0 ? "المدة: تلقائي حسب طول الاقتباس (" + look.durationSec() + " ث)" : "المدة: " + look.seconds + " ثانية";
    }

    private void fillFonts() {
        fontRow.removeAll();
        fontChips.clear();
        boolean a = look.ar();
        String[] names = a ? QuoteRenderer.FONT_AR : QuoteRenderer.FONT_EN;
        String[] specs = a ? QuoteRenderer.FONT_AR_SPEC : QuoteRenderer.FONT_EN_SPEC;
        int cur = look.font >= 0 ? look.font : QuoteRenderer.STYLE_FONT[look.style][a ? 0 : 1];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            Ui.Pill t = Ui.chip(names[i], cur == i, () -> { look.font = idx; pick(fontChips, idx); refresh(); });
            t.setLabelFont(Gfx.font(specs[i], 15));
            fontChips.add(t);
            fontRow.add(t);
        }
        fontRow.revalidate();
        fontRow.repaint();
    }

    /** Lights one chip of a group (-1 = the style's own font). */
    private void pick(List<Ui.Pill> group, int idx) {
        if (group == fontChips) {
            int cur = idx >= 0 ? idx : QuoteRenderer.STYLE_FONT[look.style][look.ar() ? 0 : 1];
            for (int i = 0; i < group.size(); i++) group.get(i).setOn(i == cur);
            return;
        }
        for (int i = 0; i < group.size(); i++) group.get(i).setOn(i == idx);
    }

    /** Dropping a picture anywhere on the design screen uses it as the photo. */
    private void acceptDrops(JComponent c) {
        c.setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) { return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor); }

            @Override public boolean importData(TransferSupport s) {
                try {
                    @SuppressWarnings("unchecked")
                    List<File> fs = (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if (fs.isEmpty()) return false;
                    useUpload(fs.get(0));
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        });
    }

    // ------------------------------------------------------------------ preview

    /** Re-draws the preview a moment after the last change (typing doesn't redraw on every letter). */
    private void refresh() {
        stopPlay();
        if (!look.lang.equals(lastLang)) { lastLang = look.lang; if (fontRow != null) fillFonts(); }
        refreshTimer.restart();
    }

    private void renderPreview() {
        if (!screen.equals("design") || look.text.isEmpty() || preview == null) return;
        final int g = gen.incrementAndGet();
        final QuoteRenderer.Look s = look.copy();
        try {
            draw.execute(() -> {
                if (g != gen.get()) return;
                try {
                    QuoteRenderer r = new QuoteRenderer(s, 540, 960);
                    BufferedImage b = new BufferedImage(540, 960, BufferedImage.TYPE_INT_RGB);
                    Graphics2D gg = b.createGraphics();
                    r.draw(gg, 1000f);
                    gg.dispose();
                    r.release();
                    ui(() -> { if (g == gen.get() && preview != null) preview.set(b); });
                } catch (Exception ex) {
                    ex.printStackTrace();
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) { }
    }

    private void togglePlay() {
        if (playing != null) { stopPlay(); renderPreview(); return; }
        final int g = gen.incrementAndGet();
        final QuoteRenderer.Look s = look.copy();
        preview.playing = true;
        preview.repaint();
        playing = draw.submit(() -> {
            QuoteRenderer r = null;
            try {
                r = new QuoteRenderer(s, 432, 768);
                BufferedImage[] buf = {new BufferedImage(432, 768, BufferedImage.TYPE_INT_RGB), new BufferedImage(432, 768, BufferedImage.TYPE_INT_RGB)};
                float d = r.duration();
                long t0 = System.nanoTime();
                int k = 0;
                while (g == gen.get() && !Thread.currentThread().isInterrupted()) {
                    float t = (System.nanoTime() - t0) / 1e9f;
                    if (t > d) break;
                    BufferedImage b = buf[k++ & 1];
                    Graphics2D gg = b.createGraphics();
                    r.draw(gg, t);
                    gg.dispose();
                    ui(() -> { if (g == gen.get() && preview != null) preview.set(b); });
                    long spent = (System.nanoTime() - t0) / 1_000_000 - Math.round(t * 1000);
                    Thread.sleep(Math.max(1, 33 - spent));
                }
            } catch (InterruptedException ignored) {
            } catch (Exception ex) {
                ex.printStackTrace();
            } finally {
                if (r != null) r.release();
                ui(() -> {
                    if (g == gen.get()) { playing = null; if (preview != null) preview.playing = false; renderPreview(); }
                });
            }
        });
    }

    private void stopPlay() {
        if (playing != null) { playing.cancel(true); playing = null; gen.incrementAndGet(); }
        if (preview != null) preview.playing = false;
    }

    /** The phone-shaped preview: exactly what the video looks like. Click = play the motion. */
    private final class Preview extends JComponent {
        BufferedImage img;
        boolean playing, hover;

        Preview() {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) { togglePlay(); }
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            });
        }

        void set(BufferedImage b) { img = b; repaint(); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Gfx.quality(g);
            int w = getWidth(), h = getHeight();
            float pw = Math.min(w, h * 9f / 16f), ph = pw * 16f / 9f;
            float x = (w - pw) / 2f, y = (h - ph) / 2f;
            Shape r = new RoundRectangle2D.Float(x, y, pw, ph, 28, 28);
            g.setColor(Ui.c(0xFF000000));
            g.fill(r);
            if (img != null) {
                g.setClip(r);
                g.drawImage(img, Math.round(x), Math.round(y), Math.round(pw), Math.round(ph), null);
                g.setClip(null);
            }
            g.setColor(Ui.c(Ui.LINE));
            g.draw(r);
            if (hover && !playing && img != null) {   // a play sign while the mouse is over it
                float cx = x + pw / 2, cy = y + ph / 2;
                g.setColor(Ui.c(0x99000000));
                g.fill(new Ellipse2D.Float(cx - 34, cy - 34, 68, 68));
                Path2D.Float p = new Path2D.Float();
                p.moveTo(cx - 10, cy - 16); p.lineTo(cx + 18, cy); p.lineTo(cx - 10, cy + 16); p.closePath();
                g.setColor(Ui.c(0xEEFFFFFF));
                g.fill(p);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ photos

    /** Saved photos of the author show at once; the online search adds more behind them. */
    private void findPhotos() {
        final QuoteSource.Quote q = quote;
        List<Photos.Photo> saved = AuthorPhotos.saved(q);
        if (!saved.isEmpty()) {
            photos = new ArrayList<>(saved);
            Ui.setPara(photoStatus, "صور " + q.person + " المحفوظة — وبيدوّر على صور تانية…");
            buildStrip();
            choosePhoto(0);
        }
        work.execute(() -> {
            List<Photos.Photo> r = Photos.forQuote(q);
            ui(() -> { if (screen.equals("design") && quote == q) setPhotos(r, true); });
        });
    }

    private void searchPhotos(String s) {
        Ui.setPara(photoStatus, "بيدوّر على «" + s + "»…");
        final QuoteSource.Quote q = quote;
        work.execute(() -> {
            List<Photos.Photo> r = Photos.search(s, q);
            ui(() -> { if (screen.equals("design")) setPhotos(r, false); });
        });
    }

    /** Your uploads first, then the author's saved photos, then the new results (no photo twice). */
    private void setPhotos(List<Photos.Photo> r, boolean auto) {
        Photos.Photo chosen = photoPick >= 0 && photoPick < photos.size() ? photos.get(photoPick) : null;
        List<Photos.Photo> list = new ArrayList<>();
        HashSet<String> keys = new HashSet<>();
        for (Photos.Photo p : photos) if (p.local != null && !p.saved) list.add(p);
        boolean personSearch = !auto && !r.isEmpty() && r.get(0).person;
        for (Photos.Photo p : AuthorPhotos.saved(quote)) {
            if (personSearch) { if (!p.key.isEmpty()) keys.add(p.key); continue; }
            list.add(p);
            if (!p.key.isEmpty()) keys.add(p.key);
        }
        for (Photos.Photo p : r) if (p.key.isEmpty() || keys.add(p.key)) list.add(p);
        photos = list;
        photoPick = -1;
        if (chosen != null) {
            for (int i = 0; i < list.size(); i++) {
                Photos.Photo p = list.get(i);
                if (p == chosen || (!p.key.isEmpty() && p.key.equals(chosen.key))
                        || (p.local != null && chosen.local != null && p.local.equals(chosen.local))) { photoPick = i; break; }
            }
        }
        boolean anyPerson = false;
        for (Photos.Photo p : list) if (p.person) { anyPerson = true; break; }
        Ui.setPara(photoStatus, list.isEmpty() ? "ملقتش صور. جرّب كلمة تانية أو ارفع صورة من عندك."
                : anyPerson ? "الأول صور قائل الاقتباس (اللي عليها «قائله»)، وبتتحفظ عندك لما تختارها."
                : "ملقتش صورة لقائله. اختار صورة أو دوّر باسمه.");
        buildStrip();
        if (auto && chosen == null && !list.isEmpty()) choosePhoto(0);
    }

    private final Map<String, BufferedImage> thumbCache = new HashMap<>();

    private void buildStrip() {
        photoStrip.removeAll();
        photoStrip.add(new Tile(Tile.UPLOAD, null, false, false, this::pickImage));
        photoStrip.add(new Tile(Tile.NONE, null, photoPick == -2, false, () -> {
            photoPick = -2;
            look.photo = null;
            photoCredit = "";
            buildStrip();
            refresh();
        }));
        for (int i = 0; i < photos.size(); i++) {
            final int idx = i;
            Photos.Photo p = photos.get(i);
            Tile t = new Tile(Tile.PHOTO, null, idx == photoPick, p.person, () -> choosePhoto(idx));
            photoStrip.add(t);
            loadThumb(p, t);
        }
        photoStrip.revalidate();
        photoStrip.repaint();
    }

    private void loadThumb(Photos.Photo p, Tile t) {
        String key = p.local != null ? p.local.getPath() : p.thumb;
        BufferedImage have = thumbCache.get(key);
        if (have != null) { t.img = have; return; }
        try {
            thumbs.execute(() -> {
                try {
                    BufferedImage b = p.local != null ? Photos.loadLocal(p.local, 300) : Photos.load(p.thumb, 300);
                    ui(() -> { thumbCache.put(key, b); t.img = b; t.repaint(); });
                } catch (Exception ignored) { }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) { }
    }

    private void choosePhoto(int idx) {
        if (idx < 0 || idx >= photos.size()) return;
        photoPick = idx;
        buildStrip();
        Photos.Photo p = photos.get(idx);
        String k = p.local != null ? p.local.getPath() : p.full;
        Ui.setPara(photoStatus, "بيحمّل الصورة…");
        work.execute(() -> {
            try {
                BufferedImage b = full.get(k);
                if (b == null) {
                    b = p.local != null ? Photos.loadLocal(p.local, 2400) : Photos.load(p.full, 2400);
                    if (full.size() > 4) full.clear();   // keep memory low
                    full.put(k, b);
                }
                float[] fc = Photos.focus(b);
                BufferedImage fb = b;
                ui(() -> {
                    if (!screen.equals("design") || photoPick != idx) return;
                    look.photo = fb;
                    look.fx = fc[0];
                    look.fy = fc[1];
                    boolean uploaded = p.local != null && !p.saved;
                    photoCredit = uploaded ? "" : p.credit;
                    // a photo of the author is kept for good, so it's there first next time
                    if (p.person && !uploaded) {
                        final QuoteSource.Quote qq = quote;
                        work.execute(() -> AuthorPhotos.remember(qq, p));
                    }
                    Ui.setPara(photoStatus, p.person ? "صورة قائل الاقتباس." : "تمام.");
                    refresh();
                });
            } catch (Exception e) {
                ui(() -> Ui.setPara(photoStatus, "الصورة دي مش راضية تتحمّل، اختار غيرها."));
            }
        });
    }

    private void pickImage() {
        FileDialog fd = new FileDialog((Frame) SwingUtilities.getWindowAncestor(root), "اختار صورة", FileDialog.LOAD);
        fd.setFile("*.jpg;*.jpeg;*.png;*.webp;*.bmp");
        fd.setFilenameFilter((d, n) -> n.toLowerCase().matches(".*\\.(jpe?g|png|webp|bmp)$"));
        fd.setVisible(true);
        if (fd.getFile() == null) return;
        useUpload(new File(fd.getDirectory(), fd.getFile()));
    }

    private void useUpload(File f) {
        if (!screen.equals("design") || f == null || !f.isFile()) return;
        Photos.Photo p = new Photos.Photo();
        p.local = f;
        List<Photos.Photo> list = new ArrayList<>();
        list.add(p);
        for (Photos.Photo o : photos) if (o.local == null || o.saved) list.add(o);
        photos = list;
        choosePhoto(0);
    }

    /** A square in the photo / clip rows: upload, none, or a picture (gold ring = chosen). */
    private static final class Tile extends JComponent {
        static final int UPLOAD = 0, NONE = 1, PHOTO = 2, CLIP = 3;
        final int kind;
        BufferedImage img;
        final boolean chosen, person;
        boolean hover;

        Tile(int kind, BufferedImage img, boolean chosen, boolean person, Runnable click) {
            this.kind = kind;
            this.img = img;
            this.chosen = chosen;
            this.person = person;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) click.run(); }
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            });
        }

        @Override public Dimension getPreferredSize() { return kind == CLIP ? new Dimension(96, 170) : new Dimension(88, 120); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Gfx.quality(g);
            int w = getWidth(), h = getHeight();
            RoundRectangle2D r = new RoundRectangle2D.Float(1, 1, w - 2, h - 2, 24, 24);
            if (kind == UPLOAD || kind == NONE) {
                boolean on = kind == NONE && chosen;
                g.setColor(Ui.c(on ? Ui.GOLD : hover ? 0xFF262631 : Ui.CARD2));
                g.fill(r);
                g.setColor(Ui.c(kind == UPLOAD ? Ui.GOLD : on ? Ui.GOLD : Ui.LINE));
                g.draw(r);
                g.setColor(Ui.c(on ? 0xFF16110A : kind == UPLOAD ? Ui.TXT : Ui.MUTE));
                g.setFont(Ui.font(true, 13));
                FontMetrics fm = g.getFontMetrics();
                String[] ls = kind == UPLOAD ? new String[]{"+", "رفع صورة"} : new String[]{"بدون", "صورة"};
                if (kind == UPLOAD) {
                    g.setStroke(new BasicStroke(2.4f));
                    float cx = w / 2f, cy = h / 2f - 16;
                    g.draw(new Line2D.Float(cx - 9, cy, cx + 9, cy));
                    g.draw(new Line2D.Float(cx, cy - 9, cx, cy + 9));
                    Gfx.drawCentre(g, ls[1], w / 2f, h / 2f + 20);
                } else {
                    Gfx.drawCentre(g, ls[0], w / 2f, h / 2f - 4);
                    Gfx.drawCentre(g, ls[1], w / 2f, h / 2f + fm.getHeight() - 6);
                }
                g.dispose();
                return;
            }
            g.setColor(Ui.c(Ui.CARD2));
            g.fill(r);
            if (img != null) {   // fill the tile, cut to fit
                g.setClip(r);
                float k = Math.max(w / (float) img.getWidth(), h / (float) img.getHeight());
                int iw = Math.round(img.getWidth() * k), ih = Math.round(img.getHeight() * k);
                g.drawImage(img, (w - iw) / 2, (h - ih) / 2, iw, ih, null);
                g.setClip(null);
            }
            if (hover && !chosen) { g.setColor(Ui.c(0x33FFFFFF)); g.fill(r); }
            if (kind == CLIP) {
                float cx = w / 2f, cy = h / 2f;
                Path2D.Float p = new Path2D.Float();
                p.moveTo(cx - 8, cy - 12); p.lineTo(cx + 13, cy); p.lineTo(cx - 8, cy + 12); p.closePath();
                g.setColor(Ui.c(0xCCFFFFFF));
                g.fill(p);
            }
            if (chosen) {
                g.setColor(Ui.c(Ui.GOLD));
                g.setStroke(new BasicStroke(3.5f));
                g.draw(new RoundRectangle2D.Float(2.5f, 2.5f, w - 5, h - 5, 22, 22));
            }
            if (person) {
                g.setFont(Ui.font(true, 11));
                FontMetrics fm = g.getFontMetrics();
                String s = "قائله";
                int tw = Math.round(Gfx.width(s, g.getFont())) + 14, th = fm.getHeight();
                float tx = (w - tw) / 2f, ty = h - th - 6;
                g.setColor(Ui.c(Ui.GOLD));
                g.fill(new RoundRectangle2D.Float(tx, ty, tw, th, 12, 12));
                g.setColor(Ui.c(0xFF16110A));
                g.drawString(s, tx + 7, ty + fm.getAscent());
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ real filmed backgrounds (Pexels)

    /** Three real clips for a scene or for words you typed. */
    private void loadClips(String query, int page) {
        if (clipStatus == null) return;
        if (StockVideo.key().isEmpty()) {
            Ui.setPara(clipStatus, "عشان المشهد يبقى فيديو حقيقي متصوّر: حط مفتاح Pexels المجاني من «الإعدادات» (pexels.com/api — دقيقة واحدة). لحد ما تحطه، المشهد بيترسم.");
            return;
        }
        clipQuery = query;
        clipPage = page;
        Ui.setPara(clipStatus, "بيدوّر على فيديوهات حقيقية…");
        work.execute(() -> {
            try {
                List<StockVideo.Clip> r = StockVideo.search(query, page);
                ui(() -> {
                    if (!screen.equals("design")) return;
                    clips = r;
                    clipPick = -1;
                    Ui.setPara(clipStatus, r.isEmpty() ? "ملقتش فيديوهات. جرّب كلمة تانية (بالإنجليزي أحسن)." : "اختار الفيديو اللي يعجبك:");
                    buildClipStrip();
                    if (!r.isEmpty()) chooseClip(0);
                });
            } catch (Exception e) {
                ui(() -> { if (screen.equals("design")) Ui.setPara(clipStatus, String.valueOf(e.getMessage())); });
            }
        });
    }

    private void buildClipStrip() {
        clipStrip.removeAll();
        for (int i = 0; i < clips.size(); i++) {
            final int idx = i;
            Tile t = new Tile(Tile.CLIP, null, idx == clipPick, false, () -> chooseClip(idx));
            clipStrip.add(t);
            String thumb = clips.get(i).thumb;
            BufferedImage have = thumbCache.get(thumb);
            if (have != null) t.img = have;
            else try {
                thumbs.execute(() -> {
                    try {
                        BufferedImage b = Photos.load(thumb, 300);
                        ui(() -> { thumbCache.put(thumb, b); t.img = b; t.repaint(); });
                    } catch (Exception ignored) { }
                });
            } catch (java.util.concurrent.RejectedExecutionException ignored) { }
        }
        clipStrip.revalidate();
        clipStrip.repaint();
    }

    private void chooseClip(int idx) {
        if (idx < 0 || idx >= clips.size()) return;
        clipPick = idx;
        buildClipStrip();
        StockVideo.Clip cl = clips.get(idx);
        if (clipJob != null) clipJob.cancel(true);
        Ui.setPara(clipStatus, "بيحمّل الفيديو…");
        clipJob = work.submit(() -> {
            try {
                File f = StockVideo.download(cl, x -> ui(() -> {
                    if (clipPick == idx) Ui.setPara(clipStatus, "بيحمّل الفيديو… " + Math.round(x * 100) + "%");
                }));
                ui(() -> {
                    if (!screen.equals("design") || clipPick != idx) return;
                    look.clip = f;
                    clipCredit = "Video: " + (cl.user.isEmpty() ? "Pexels" : cl.user + " on Pexels");
                    Ui.setPara(clipStatus, "تمام — فيديو حقيقي" + (cl.user.isEmpty() ? "" : " من تصوير " + cl.user) + ". اضغط على المعاينة تشوفه بيتحرك.");
                    refresh();
                });
            } catch (Exception e) {
                ui(() -> { if (clipPick == idx) Ui.setPara(clipStatus, "الفيديو ده ماتحمّلش، اختار غيره."); });
            }
        });
    }

    // ------------------------------------------------------------------ make

    private void make() {
        if (look.text.isEmpty()) { toast("الاقتباس فاضي."); return; }
        stopPlay();
        final QuoteRenderer.Look s = look.copy();
        final QuoteSource.Quote q = new QuoteSource.Quote();
        q.text = s.text; q.person = s.person; q.source = s.source; q.lang = s.lang;
        q.personEn = quote.personEn; q.cat = quote.cat; q.title = quote.text.equals(s.text) ? quote.title : ""; q.tags = quote.tags;
        final String credit = s.style == 5 ? (s.clip != null && !clipCredit.isEmpty() ? "\n\n" + clipCredit : "")
                : photoCredit.isEmpty() ? "" : "\n\nPhoto: " + photoCredit;

        Ui.Col body = Ui.col();
        Ui.Label t = Ui.text("بيعمل الفيديو…", 15, Ui.TXT, true);
        body.put(t, 0);
        JProgressBar bar = new JProgressBar(0, 1000);
        bar.setPreferredSize(new Dimension(360, 8));
        body.put(bar, 14);
        JDialog[] d = new JDialog[1];
        Future<?>[] job = new Future<?>[1];
        body.put(Ui.buttons(Ui.button("إلغاء", false, () -> { if (job[0] != null) job[0].cancel(true); d[0].dispose(); })), 6);
        d[0] = Ui.dialog(root, null, body, 420);
        d[0].setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        long t0 = System.currentTimeMillis();
        job[0] = work.submit(() -> {
            try {
                File f = QuoteVideo.make(s, x -> ui(() -> bar.setValue(Math.round(x * 1000))));
                long secs = (System.currentTimeMillis() - t0) / 1000;
                String title = QuoteSource.title(q);
                String desc = QuoteSource.description(q) + credit;
                Store.setLast(SEC, System.currentTimeMillis());
                addHistory(q, f, title, desc);
                seen.add(QuoteSource.norm(q.text));
                ui(() -> {
                    d[0].dispose();
                    toast("اتعمل في " + Math.max(1, secs) + " ثانية — محفوظ في Videos\\Studio\\Quotes");
                    done(f, title, desc);
                });
            } catch (Exception e) {
                ui(() -> {
                    d[0].dispose();
                    if (!(e instanceof InterruptedException) && !Thread.currentThread().isInterrupted()) toast("ماتعملش: " + e.getMessage());
                });
            }
        });
        d[0].setVisible(true);
    }

    /** The finished video: plays silently on a loop, with copy buttons for YouTube and a picture for X. */
    private void done(File f, String title, String desc) {
        Loop loop = new Loop(f);
        Ui.Col info = Ui.col();
        info.put(Ui.para(title, 15, Ui.TXT, true), 0);
        info.put(Ui.text(f.getName(), 12, Ui.MUTE, false), 4);
        // copy each one on its own, to paste into its own box on YouTube
        JPanel copies = new JPanel(new java.awt.GridLayout(0, 1, 0, 8));
        copies.setOpaque(false);
        copies.add(Ui.button("نسخ العنوان", false, () -> copy(title, "اتنسخ العنوان")));
        copies.add(Ui.button("نسخ الوصف", false, () -> copy(desc, "اتنسخ الوصف")));
        copies.add(Ui.button("شغّل الفيديو", false, () -> openFile(f)));
        copies.add(Ui.button("افتح الفولدر", false, () -> showInFolder(f)));
        copies.add(Ui.button("حفظ صورة (لـ X)", false, () -> savePicture(f)));
        info.put(copies, 16);
        JPanel body = new JPanel(new BorderLayout(18, 0));
        body.setOpaque(false);
        body.setComponentOrientation(Ui.RTL);
        body.add(info, BorderLayout.CENTER);
        body.add(loop, BorderLayout.LINE_END);
        JDialog[] d = new JDialog[1];
        Ui.Col all = Ui.col();
        all.put(body, 0);
        all.put(Ui.buttons(Ui.button("تمام", true, () -> d[0].dispose())), 4);
        d[0] = Ui.dialog(root, "الفيديو جاهز", all, 640);
        d[0].addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { loop.stop(); }
        });
        loop.start();
        d[0].setVisible(true);
    }

    private void copy(String s, String msg) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(s), null);
        toast(msg);
    }

    private void openFile(File f) {
        try { Desktop.getDesktop().open(f); } catch (Exception e) { toast("مقدرتش أفتح الفيديو."); }
    }

    private void showInFolder(File f) {
        try {
            if (System.getProperty("os.name", "").toLowerCase().contains("win"))
                new ProcessBuilder("explorer.exe", "/select,", f.getAbsolutePath()).start();
            else Desktop.getDesktop().open(f.getParentFile());
        } catch (Exception e) {
            toast("مقدرتش أفتح الفولدر.");
        }
    }

    /** The last moment of the video as a full-size picture, in Pictures\Studio. */
    private void savePicture(File video) {
        work.execute(() -> {
            float d = Ffmpeg.duration(video);
            BufferedImage b = Ffmpeg.still(video, Math.max(0, d - 0.2f), QuoteVideo.WIDTH, QuoteVideo.HEIGHT);
            if (b == null) { ui(() -> toast("مقدرتش أطلّع صورة من الفيديو.")); return; }
            try {
                File out = new File(Store.pictures(), video.getName().replaceAll("\\.mp4$", "") + ".png");
                javax.imageio.ImageIO.write(b, "png", out);
                ui(() -> { toast("اتحفظت الصورة في Pictures\\Studio"); showInFolder(out); });
            } catch (Exception e) {
                ui(() -> toast("مقدرتش أحفظ الصورة."));
            }
        });
    }

    /** The finished video, small and silent, playing on a loop. */
    private static final class Loop extends JComponent {
        private final File f;
        private volatile boolean run;
        private volatile BufferedImage img;

        Loop(File f) {
            this.f = f;
            setPreferredSize(new Dimension(234, 416));
        }

        void start() {
            run = true;
            Thread th = new Thread(() -> {
                Ffmpeg.Frames fr = new Ffmpeg.Frames(f, 270, 480, 30);
                long t0 = System.nanoTime();
                try {
                    while (run) {
                        float t = (System.nanoTime() - t0) / 1e9f;
                        BufferedImage b = fr.at(t);
                        if (b == null) break;
                        BufferedImage copy = new BufferedImage(270, 480, BufferedImage.TYPE_INT_RGB);
                        Graphics2D g = copy.createGraphics();
                        g.drawImage(b, 0, 0, null);
                        g.dispose();
                        img = copy;
                        repaint();
                        Thread.sleep(33);
                    }
                } catch (InterruptedException ignored) {
                } finally {
                    fr.close();
                }
            }, "loop");
            th.setDaemon(true);
            th.start();
        }

        void stop() { run = false; }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Gfx.quality(g);
            int w = getWidth(), h = getHeight();
            float pw = Math.min(w, h * 9f / 16f), ph = pw * 16f / 9f;
            float x = (w - pw) / 2f, y = (h - ph) / 2f;
            Shape r = new RoundRectangle2D.Float(x, y, pw, ph, 24, 24);
            g.setColor(Ui.c(0xFF000000));
            g.fill(r);
            BufferedImage b = img;
            if (b != null) {
                g.setClip(r);
                g.drawImage(b, Math.round(x), Math.round(y), Math.round(pw), Math.round(ph), null);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ the three steps

    /** "اختار — راجع وصمّم — الفيديو", the current one lit, the same in every section. */
    private static final class StepsBar extends JComponent {
        static final String[] NAMES = {"اختار", "راجع وصمّم", "الفيديو"};
        final int step;

        StepsBar(int step) { this.step = step; }

        @Override public Dimension getPreferredSize() { return new Dimension(400, 30); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Gfx.quality(g);
            int w = getWidth(), h = getHeight();
            float cy = h / 2f;
            float x = w;   // right to left
            java.awt.Font bold = Ui.font(true, 13.5f), reg = Ui.font(false, 13.5f), num = Ui.font(true, 12);
            float lineSpace = 0;
            float[] widths = new float[3];
            for (int i = 0; i < 3; i++) widths[i] = 24 + 6 + Gfx.width(NAMES[i], i + 1 == step ? bold : reg) + 8;
            lineSpace = Math.max(16, (w - widths[0] - widths[1] - widths[2]) / 2f - 8);
            for (int i = 0; i < 3; i++) {
                boolean on = i + 1 == step, done = i + 1 < step;
                float d = 24;
                Ellipse2D.Float c = new Ellipse2D.Float(x - d, cy - d / 2, d, d);
                if (on) { g.setColor(Ui.c(Ui.GOLD)); g.fill(c); }
                else { g.setColor(Ui.c(Ui.BG)); g.fill(c); g.setColor(Ui.c(done ? Ui.GOLD : Ui.LINE)); g.draw(c); }
                g.setFont(num);
                FontMetrics fm = g.getFontMetrics();
                String n = String.valueOf(i + 1);
                g.setColor(Ui.c(on ? 0xFF16110A : done ? Ui.GOLD : Ui.MUTE));
                g.drawString(n, x - d / 2 - fm.stringWidth(n) / 2f, cy - fm.getHeight() / 2f + fm.getAscent());
                x -= d + 6;
                g.setFont(on ? bold : reg);
                fm = g.getFontMetrics();
                g.setColor(Ui.c(on ? Ui.TXT : Ui.MUTE));
                Gfx.drawRight(g, NAMES[i], x, cy - fm.getHeight() / 2f + fm.getAscent());
                x -= Gfx.width(NAMES[i], g.getFont()) + 8;
                if (i < 2) {
                    g.setColor(Ui.c(done ? Ui.GOLD : Ui.LINE));
                    g.setStroke(new BasicStroke(1.5f));
                    g.draw(new Line2D.Float(x - lineSpace, cy, x, cy));
                    x -= lineSpace + 8;
                }
            }
            g.dispose();
        }
    }
}
