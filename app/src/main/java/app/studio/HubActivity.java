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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The first screen: one tile per section, each showing when it last made a video. */
public class HubActivity extends Activity {
    static final String[] NAMES = {"اقتباسات", "Reel", "كورة", "بيت", "مواعيد النشر", "تلقائي"};
    static final String[] SUBS = {"اقتباس عربي أو إنجليزي فوق صورة قائله", "فيديو من عنوان أو حدث", "أرقام وكويز", "شعر، قرآن، حديث، قصص", "تذكير بمواعيد نشر الشورتس وعدد المشتركين", "Studio يعمل الفيديوهات لوحده في مواعيدها ويقولك «جاهز»"};
    static final int[] ICONS = {R.drawable.i_quote, R.drawable.i_clapperboard, R.drawable.i_trophy, R.drawable.i_feather, R.drawable.i_calendar_clock, R.drawable.i_zap};
    /** Each section's own colours: the light corner and the deep one. */
    static final int[] TINTS = {0xFFEE9B34, 0xFFFF6A7C, 0xFF2BBE84, 0xFF6C8CFF, 0xFFC765F2, 0xFF22B4CC};
    static final int[] DEEP = {0xFFB8481A, 0xFFB8235F, 0xFF07664C, 0xFF4433C4, 0xFF6E2BC0, 0xFF0A5C93};
    /** Every section lives inside Studio. */
    static final Class<?>[] SCREEN = {QuotesActivity.class, app.studio.reel.MainActivity.class,
            app.studio.kora.MainActivity.class, app.studio.bayt.MainActivity.class, app.studio.slot.MainActivity.class};
    static final String[] FOLDER = {"Studio/Quotes", "Reel", "Kora", "Bayt"};

    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final TextView[] lastViews = new TextView[5];
    private TextView heroNext;
    private boolean askedPerm;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                    in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        ScrollView sv = new ScrollView(this);
        sv.setId(R.id.hub_scroll);   // so changing the colours keeps the place on the page
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = Ui.col(this);
        int p = Ui.dp(this, 16);
        col.setPadding(p, p, p, Ui.dp(this, 48));
        sv.addView(col);
        root.addView(sv);
        setContentView(root);

        // the top row: badge, name, colours and keys
        LinearLayout top = Ui.row(this);
        ImageView badge = new ImageView(this);
        badge.setImageResource(R.drawable.i_clapperboard);
        badge.setColorFilter(Skin.ON);
        int bp = Ui.dp(this, 9);
        badge.setPadding(bp, bp, bp, bp);
        badge.setBackground(Skin.main(this, 14));
        top.addView(badge, Ui.lp(Ui.dp(this, 42), Ui.dp(this, 42)));
        TextView app = Ui.text(this, "Studio", 24, Ui.TXT, true);
        LinearLayout.LayoutParams al = Ui.weight(1);
        al.setMarginStart(Ui.dp(this, 12));
        top.addView(app, al);
        top.addView(round(R.drawable.i_palette, "الألوان", v -> showColours()));
        View keys = round(R.drawable.i_key_round, "مفاتيح API", v -> showKeys());
        top.addView(keys);
        ((LinearLayout.LayoutParams) keys.getLayoutParams()).setMarginStart(Ui.dp(this, 10));
        col.addView(top);

        // the glowing card: the greeting and the next posting time
        LinearLayout hero = Ui.col(this);
        hero.setMinimumHeight(Ui.dp(this, 176));
        hero.setPadding(Ui.dp(this, 22), Ui.dp(this, 22), Ui.dp(this, 22), Ui.dp(this, 22));
        TextView hi = Ui.text(this, "هتعمل إيه\nالنهارده؟", 30, 0xFFFFFFFF, true);
        hi.setLineSpacing(0, 0.78f);
        hero.addView(hi);
        heroNext = Ui.text(this, "", 13, 0xFFFFFFFF, true);
        heroNext.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 7));
        heroNext.setBackground(Ui.round(this, 0x4D3A1204, 50));
        hero.addView(heroNext, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.margins(this, heroNext, 0, 12, 0, 0);
        Ui.pressable(this, hero, Skin.hero(this, Skin.now, 32));
        hero.setOnClickListener(v -> open(4));
        col.addView(hero);
        Ui.margins(this, hero, 0, 16, 0, 0);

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
            Ui.margins(this, line, 0, 12, 0, 0);
        }
        // posting schedule: one wide tile under the four video sections
        View slot = tile(4);
        col.addView(slot, new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.margins(this, slot, 0, 12, 0, 0);

        // auto mode: Studio makes the videos by itself at their times
        LinearLayout auto = tile(5);
        col.addView(auto, new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.margins(this, auto, 0, 12, 0, 0);

        startSide(col);
        if (b == null) for (int k = 0; k < col.getChildCount(); k++) Skin.rise(col.getChildAt(k), k);
    }

    /** Every line starts from the right here, also names in English letters. */
    private static void startSide(View v) {
        if (v instanceof TextView) {
            v.setTextDirection(View.TEXT_DIRECTION_RTL);
            v.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        } else if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) startSide(((ViewGroup) v).getChildAt(i));
        }
    }

    /** A round button in the top row. */
    private View round(int icon, String says, View.OnClickListener on) {
        ImageView v = new ImageView(this);
        v.setImageResource(icon);
        v.setColorFilter(Ui.TXT);
        int p = Ui.dp(this, 13);
        v.setPadding(p, p, p, p);
        v.setContentDescription(says);
        Skin.press(v, Skin.card(this, 50));
        v.setOnClickListener(on);
        v.setLayoutParams(Ui.lp(Ui.dp(this, 48), Ui.dp(this, 48)));
        return v;
    }

    /** Seven palettes, each shown as a small glowing card. The whole app changes at once. */
    private void showColours() {
        final String[] ar = {"غروب", "شفق", "محيط", "وردي", "زمرد", "ليل", "دافي"};
        LinearLayout grid = Ui.col(this);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = Ui.dp(this, 16);
        grid.setPadding(p, Ui.dp(this, 14), p, p);
        AlertDialog d = new AlertDialog.Builder(this, Skin.dialog()).setTitle("الألوان").setView(grid).create();
        for (int r = 0; r < 3; r++) {
            LinearLayout line = Ui.row(this);
            // the light one first, across the whole line
            for (int k = 0; k < (r == 0 ? 1 : 3); k++) {
                final int i = r == 0 ? Skin.WARM : (r - 1) * 3 + k;
                LinearLayout cell = Ui.col(this);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(Ui.dp(this, 5), Ui.dp(this, 5), Ui.dp(this, 5), Ui.dp(this, 8));
                View pic = new View(this);
                pic.setBackground(Skin.hero(this, i, 18));
                cell.addView(pic, Ui.lp(-1, Ui.dp(this, 76)));
                TextView n = Ui.text(this, ar[i], 14, Ui.TXT, i == Skin.now);
                n.setGravity(Gravity.CENTER);
                cell.addView(n);
                Ui.margins(this, n, 0, 6, 0, 0);
                GradientDrawable edge = Ui.round(this, 0x00000000, 24);
                if (i == Skin.now) edge.setStroke(Ui.dp(this, 2), Ui.GOLD);
                Ui.pressable(this, cell, edge);
                cell.setOnClickListener(v -> {
                    d.dismiss();
                    if (i == Skin.now) return;
                    Skin.choose(this, i);
                    Ui.colours();
                    recreate();
                });
                line.addView(cell, Ui.weight(1));
            }
            grid.addView(line);
        }
        d.show();
    }

    private TextView autoNext;

    private LinearLayout tile(int i) {
        boolean wide = i >= 4;
        LinearLayout t = wide ? Ui.row(this) : Ui.col(this);
        int p = Ui.dp(this, 16);
        t.setPadding(p, p, p, p);
        // warm: the section's colour as a soft wash with dark writing; the dark looks keep it vivid
        boolean soft = Skin.LIGHT;
        int ink = soft ? Ui.TXT : 0xFFFFFFFF;
        Ui.pressable(this, t, soft ? Skin.blend(this, Skin.mix(0xFFFFFFFF, TINTS[i], 0.20f), Skin.mix(0xFFFFFFFF, TINTS[i], 0.42f), 28)
                : Skin.blend(this, TINTS[i], DEEP[i], 28));

        ImageView icon = new ImageView(this);
        icon.setImageResource(ICONS[i]);
        icon.setColorFilter(0xFFFFFFFF);
        int q = Ui.dp(this, 12);
        icon.setPadding(q, q, q, q);
        icon.setBackground(soft ? Skin.blend(this, TINTS[i], Skin.mix(TINTS[i], DEEP[i], 0.55f), 18) : Skin.glass(this, 18));
        t.addView(icon, Ui.lp(Ui.dp(this, 52), Ui.dp(this, 52)));

        LinearLayout words = wide ? Ui.col(this) : t;
        if (wide) {
            LinearLayout.LayoutParams lp = Ui.weight(1);
            lp.setMarginStart(Ui.dp(this, 14));
            t.addView(words, lp);
        } else {
            t.setMinimumHeight(Ui.dp(this, 200));
            t.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        }
        TextView name = Ui.text(this, NAMES[i], 22, ink, true);
        words.addView(name);
        if (!wide) Ui.margins(this, name, 0, 10, 0, 0);
        TextView sub = Ui.text(this, SUBS[i], 13, soft ? 0xFF4A4552 : 0xF2FFFFFF, false);
        sub.setMaxLines(2);
        words.addView(sub);
        TextView last = Ui.text(this, i < 4 ? Ui.ago(0) : "", 12, soft ? DEEP[i] : 0xFFFFFFFF, true);
        last.setPadding(Ui.dp(this, 10), Ui.dp(this, 3), Ui.dp(this, 10), Ui.dp(this, 4));
        last.setBackground(Ui.round(this, soft ? 0xB3FFFFFF : 0x33000000, 50));
        words.addView(last, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.margins(this, last, 0, 8, 0, 0);
        if (i == 5) autoNext = last; else lastViews[i] = last;
        t.setOnClickListener(v -> { if (i == 5) startActivity(new Intent(this, AutoActivity.class)); else open(i); });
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
        heroNext.setText(nextSlot());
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
            TextView l = Ui.text(this, NAMES[i], 14, Skin.LIGHT ? DEEP[i] : TINTS[i], true);
            col.addView(l);
            Ui.margins(this, l, 0, 14, 0, 4);
            f[i] = Ui.field(this, "AIza…", 1);
            f[i].setText(Prefs.key(this, Prefs.SECTIONS[i]));
            f[i].setTextDirection(View.TEXT_DIRECTION_LTR);
            col.addView(f[i]);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        AlertDialog d = new AlertDialog.Builder(this, Skin.dialog())
                .setTitle("مفاتيح API")
                .setView(sv)
                .setPositiveButton("حفظ", (x, y) -> {
                    for (int i = 0; i < 4; i++) Prefs.setKey(this, Prefs.SECTIONS[i], f[i].getText().toString());
                    Toast.makeText(this, "اتحفظت", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("إلغاء", null)
                .create();
        d.show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ex.shutdownNow();
    }

}
