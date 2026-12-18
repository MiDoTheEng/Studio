package app.studio;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The first screen: one tile per section, each showing when it last made a video. */
public class HubActivity extends Activity {
    static final String[] NAMES = {"اقتباسات", "Reel", "كورة", "بيت", "مواعيد النشر"};
    static final String[] SUBS = {"اقتباس عربي أو إنجليزي فوق صورة قائله", "فيديو من عنوان أو حدث", "أرقام وكويز", "شعر، قرآن، حديث، قصص", "تذكير بمواعيد نشر الشورتس وعدد المشتركين"};
    static final String[] GLYPHS = {"”", "▶", "⚽", "بيت", "\u23F0"};
    static final int[] TINTS = {0xFFE8B86D, 0xFFFF7A6B, 0xFF63D69A, 0xFF8FB4FF, 0xFFE07AD6};
    /** Every section lives inside Studio. */
    static final Class<?>[] SCREEN = {QuotesActivity.class, app.studio.reel.MainActivity.class,
            app.studio.kora.MainActivity.class, app.studio.bayt.MainActivity.class, app.studio.slot.MainActivity.class};
    static final String[] FOLDER = {"Studio/Quotes", "Reel", "Kora", "Bayt"};

    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final TextView[] lastViews = new TextView[5];
    private boolean askedPerm;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                    in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        ScrollView sv = new ScrollView(this);
        LinearLayout col = Ui.col(this);
        int p = Ui.dp(this, 20);
        col.setPadding(p, p, p, Ui.dp(this, 48));
        sv.addView(col);
        root.addView(sv);
        setContentView(root);

        LinearLayout head = Ui.row(this);
        LinearLayout ht = Ui.col(this);
        ht.addView(Ui.text(this, "Studio", 30, Ui.TXT, true));
        ht.addView(Ui.text(this, "هتعمل إيه النهارده؟", 15, Ui.MUTE, false));
        head.addView(ht, Ui.weight(1));
        TextView keys = Ui.text(this, "مفاتيح API", 13, Ui.TXT, true);
        keys.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        Ui.pressable(this, keys, Ui.roundStroke(this, Ui.CARD, Ui.LINE, 50));
        keys.setOnClickListener(v -> showKeys());
        head.addView(keys);
        col.addView(head);

        int gap = Ui.dp(this, 12);
        for (int r = 0; r < 2; r++) {
            LinearLayout line = Ui.row(this);
            line.setGravity(Gravity.TOP);
            for (int k = 0; k < 2; k++) {
                int i = r * 2 + k;
                View t = tile(i);
                // tiles size themselves to their text (no cut-off lines with large fonts); the row makes both equal
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
                if (k == 0) lp.setMarginEnd(gap);
                line.addView(t, lp);
            }
            col.addView(line);
            Ui.margins(this, line, 0, r == 0 ? 22 : 12, 0, 0);
        }
        // posting schedule: one wide tile under the four video sections
        View slot = tile(4);
        col.addView(slot, new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.margins(this, slot, 0, 12, 0, 0);

        // auto mode: Studio makes the videos by itself at their times
        LinearLayout auto = Ui.col(this);
        auto.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        GradientDrawable ag = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Ui.alpha(0xFF9BE7C4, 0.20f), Ui.CARD});
        ag.setCornerRadius(Ui.dp(this, 22));
        ag.setStroke(Ui.dp(this, 1), Ui.alpha(0xFF9BE7C4, 0.35f));
        Ui.pressable(this, auto, ag);
        auto.addView(Ui.text(this, "⚡ تلقائي", 20, Ui.TXT, true));
        auto.addView(Ui.text(this, "Studio يعمل الفيديوهات لوحده في مواعيدها ويقولك «جاهز»", 12, Ui.MUTE, false));
        autoNext = Ui.text(this, "", 11, 0xFF9BE7C4, true);
        auto.addView(autoNext);
        Ui.margins(this, autoNext, 0, 8, 0, 0);
        auto.setOnClickListener(v -> startActivity(new Intent(this, AutoActivity.class)));
        col.addView(auto, new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.margins(this, auto, 0, 12, 0, 0);
    }

    private TextView autoNext;

    private View tile(int i) {
        LinearLayout t = Ui.col(this);
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 14));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Ui.alpha(TINTS[i], 0.22f), Ui.CARD});
        g.setCornerRadius(Ui.dp(this, 22));
        g.setStroke(Ui.dp(this, 1), Ui.alpha(TINTS[i], 0.35f));
        Ui.pressable(this, t, g);

        TextView glyph = Ui.text(this, GLYPHS[i], i == 0 ? 64 : (i == 3 ? 30 : i == 4 ? 26 : 34), TINTS[i], true);
        glyph.setIncludeFontPadding(false);
        LinearLayout.LayoutParams gl = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, i == 4 ? 40 : 62));
        t.addView(glyph, gl);
        t.setMinimumHeight(Ui.dp(this, i == 4 ? 0 : 200));
        View spacer = new View(this);
        t.addView(spacer, new LinearLayout.LayoutParams(1, Ui.dp(this, i == 4 ? 4 : 10)));
        t.addView(Ui.text(this, NAMES[i], 20, Ui.TXT, true));
        TextView sub = Ui.text(this, SUBS[i], 12, Ui.MUTE, false);
        sub.setMaxLines(2);
        t.addView(sub);
        TextView last = Ui.text(this, Ui.ago(0), 11, Ui.alpha(TINTS[i], 0.95f), true);
        lastViews[i] = last;
        t.addView(last);
        Ui.margins(this, last, 0, 8, 0, 0);
        t.setOnClickListener(v -> open(i));
        return t;
    }

    private void open(int i) {
        startActivity(new Intent(this, SCREEN[i]));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!askedPerm && !Prefs.p(this).getBoolean("askedPerms2", false)
                && (checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)) {
            askedPerm = true;
            Prefs.p(this).edit().putBoolean("askedPerms2", true).apply();
            // notifications: Studio itself reminds you when it's time to post
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        refreshLast();
        String crash = Prefs.p(this).getString("crash", "");
        if (!crash.isEmpty()) {
            Prefs.p(this).edit().remove("crash").apply();
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Studio وقف المرة اللي فاتت")
                    .setMessage("انسخ التفاصيل دي وابعتهالي عشان أصلّحه:\n\n" + crash)
                    .setPositiveButton("نسخ", (d, w) -> ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                            .setPrimaryClip(android.content.ClipData.newPlainText("crash", crash)))
                    .setNegativeButton("إغلاق", null).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        refreshLast();
    }

    /** Studio's own record, or the newest video in that section's Movies folder, whichever is later. */
    private void refreshLast() {
        long[] own = new long[4];
        lastViews[4].setText(nextSlot());
        if (autoNext != null) autoNext.setText(AutoActivity.nextText(this));
        for (int i = 0; i < 4; i++) {
            own[i] = Prefs.last(this, Prefs.SECTIONS[i]);
            lastViews[i].setText(Ui.ago(own[i]));
        }
        final boolean canRead = checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
        ex.execute(() -> {
            long[] t = own.clone();
            for (int i = 0; i < 4; i++) {
                if (i > 0 && !canRead) continue;
                t[i] = Math.max(t[i], newest(FOLDER[i]));
            }
            // keep the next posting reminder armed (one alarm, no background service)
            try { app.studio.slot.Reminders.INSTANCE.reschedule(this); } catch (Throwable ignored) { }
            Auto.schedule(this);
            ui.post(() -> { for (int i = 0; i < 4; i++) lastViews[i].setText(Ui.ago(t[i])); });
        });
    }

    /** "Next reminder: Thursday 8:30 pm", from the posting schedule. */
    private String nextSlot() {
        try {
            app.studio.slot.Store.INSTANCE.load(this);
            Long t = app.studio.slot.Store.INSTANCE.nextAfter(java.time.LocalDateTime.now());
            if (t == null) return "ضيف قنواتك ومواعيدها وهيفكّرك بنفسه";
            java.time.ZonedDateTime z = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault());
            String day = z.toLocalDate().equals(java.time.LocalDate.now()) ? "النهارده"
                    : z.toLocalDate().equals(java.time.LocalDate.now().plusDays(1)) ? "بكرة"
                    : z.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL, new java.util.Locale("ar"));
            return "التذكير الجاي: " + day + " " + z.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", new java.util.Locale("ar")));
        } catch (Throwable e) {
            return "";
        }
    }

    private long newest(String folder) {
        try (Cursor c = getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns.DATE_ADDED},
                MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?", new String[]{"Movies/" + folder + "/%"},
                MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            if (c != null && c.moveToFirst()) return c.getLong(0) * 1000L;
        } catch (Exception ignored) { }
        return 0;
    }

    /** One key per section: each can be from a different Google account. */
    private void showKeys() {
        LinearLayout col = Ui.col(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = Ui.dp(this, 20);
        col.setPadding(p, Ui.dp(this, 8), p, 0);
        col.addView(Ui.text(this, "كل قسم له مفتاح Gemini خاص بيه، فممكن كل واحد يبقى من حساب جوجل مختلف ومحدش ياكل من حصة التاني.", 13, Ui.MUTE, false));
        EditText[] f = new EditText[4];
        for (int i = 0; i < 4; i++) {
            TextView l = Ui.text(this, NAMES[i], 14, TINTS[i], true);
            col.addView(l);
            Ui.margins(this, l, 0, 14, 0, 4);
            f[i] = Ui.field(this, "AIza…", 1);
            f[i].setText(Prefs.key(this, Prefs.SECTIONS[i]));
            f[i].setTextDirection(View.TEXT_DIRECTION_LTR);
            col.addView(f[i]);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("مفاتيح API")
                .setView(sv)
                .setPositiveButton("حفظ", (x, y) -> {
                    for (int i = 0; i < 4; i++) Prefs.setKey(this, Prefs.SECTIONS[i], f[i].getText().toString());
                    Toast.makeText(this, "اتحفظت", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("إلغاء", null)
                .create();
        d.show();
        d.getWindow().setBackgroundDrawable(Ui.round(this, Ui.CARD, 20));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ex.shutdownNow();
    }

}
