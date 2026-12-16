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
    static final String[] NAMES = {"اقتباسات", "Reel", "كورة", "بيت"};
    static final String[] SUBS = {"اقتباس عربي أو إنجليزي فوق صورة قائله", "فيديو من عنوان أو حدث", "إحصائيات، كويز، أهداف", "شعر، قرآن، حديث، قصص"};
    static final String[] GLYPHS = {"”", "▶", "⚽", "بيت"};
    static final int[] TINTS = {0xFFE8B86D, 0xFFFF7A6B, 0xFF63D69A, 0xFF8FB4FF};
    /** The section's older stand-alone app, opened until the section is moved inside Studio. */
    static final String[] PKG = {null, "app.reel.shorts", "app.kora.shorts", "app.bayt.poetry"};
    static final String[] FOLDER = {"Studio/Quotes", "Reel", "Kora", "Bayt"};

    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final TextView[] lastViews = new TextView[4];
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
        col.setPadding(p, p, p, p);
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
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 210), 1);
                if (k == 0) lp.setMarginEnd(gap);
                line.addView(t, lp);
            }
            col.addView(line);
            Ui.margins(this, line, 0, r == 0 ? 22 : 12, 0, 0);
        }

        TextView note = Ui.text(this, "Reel وكورة وبيت بيفتحوا تطبيقاتهم الحالية لحد ما ينتقلوا جوه Studio واحد ورا التاني.", 12, Ui.MUTE, false);
        col.addView(note);
        Ui.margins(this, note, 4, 18, 4, 0);
    }

    private View tile(int i) {
        LinearLayout t = Ui.col(this);
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 14));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Ui.alpha(TINTS[i], 0.22f), Ui.CARD});
        g.setCornerRadius(Ui.dp(this, 22));
        g.setStroke(Ui.dp(this, 1), Ui.alpha(TINTS[i], 0.35f));
        Ui.pressable(this, t, g);

        TextView glyph = Ui.text(this, GLYPHS[i], i == 0 ? 64 : (i == 3 ? 30 : 34), TINTS[i], true);
        glyph.setIncludeFontPadding(false);
        LinearLayout.LayoutParams gl = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 62));
        t.addView(glyph, gl);
        View spacer = new View(this);
        t.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));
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
        if (i == 0) {
            startActivity(new Intent(this, QuotesActivity.class));
            return;
        }
        Intent l = getPackageManager().getLaunchIntentForPackage(PKG[i]);
        if (l == null) {
            Toast.makeText(this, "تطبيق " + NAMES[i] + " مش متسطّب على الجهاز ده لسه.", Toast.LENGTH_LONG).show();
            return;
        }
        startActivity(l);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!askedPerm && checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED
                && !Prefs.p(this).getBoolean("askedVideoPerm", false)) {
            askedPerm = true;
            Prefs.p(this).edit().putBoolean("askedVideoPerm", true).apply();
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_VIDEO}, 1);
        }
        refreshLast();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        refreshLast();
    }

    /** Studio's own record, or the newest video in that section's Movies folder, whichever is later. */
    private void refreshLast() {
        long[] own = new long[4];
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
            ui.post(() -> { for (int i = 0; i < 4; i++) lastViews[i].setText(Ui.ago(t[i])); });
        });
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
