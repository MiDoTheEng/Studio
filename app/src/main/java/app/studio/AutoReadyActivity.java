package app.studio;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

/** "الفيديو جاهز": watch it, copy the title/description, open it in YouTube to add a sound and post. */
public class AutoReadyActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        Uri uri = Uri.parse(i.getStringExtra("uri"));
        String title = i.getStringExtra("title"), desc = i.getStringExtra("desc"), name = i.getStringExtra("name");

        ScrollView sv = new ScrollView(this);
        sv.setBackground(Skin.page());
        sv.setFillViewport(true);
        LinearLayout col = Ui.col(this);
        int p = Ui.dp(this, 18);
        col.setPadding(p, p, p, p);
        sv.addView(col);

        col.addView(Ui.text(this, "الفيديو جاهز ✓", 22, Ui.TXT, true));
        col.addView(Ui.text(this, name == null ? "" : name, 14, Ui.MUTE, false));

        VideoView vv = new VideoView(this);
        vv.setVideoURI(uri);
        vv.setOnPreparedListener(mp -> { mp.setLooping(true); mp.setVolume(0, 0); vv.start(); });
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(Ui.dp(this, 198), Ui.dp(this, 352));
        vl.gravity = Gravity.CENTER_HORIZONTAL;
        vl.topMargin = Ui.dp(this, 14);
        col.addView(vv, vl);

        TextView open = Ui.button(this, "▶  افتحه في يوتيوب وانشره", true, v -> toYouTube(uri, title, desc));
        Ui.margins(this, open, 0, 16, 0, 0);
        col.addView(open);
        TextView tip = Ui.text(this, "في يوتيوب: العنوان بيتحط لوحده، والوصف اتنسخ — الصقه. ولو عايز صوت، اختاره من «إضافة صوت».",
                13, Ui.MUTE, false);
        Ui.margins(this, tip, 0, 8, 0, 0);
        col.addView(tip);

        col.addView(section("العنوان", title));
        col.addView(Ui.button(this, "نسخ العنوان", false, v -> copy("العنوان", title)));
        col.addView(section("الوصف", desc));
        col.addView(Ui.button(this, "نسخ الوصف", false, v -> copy("الوصف", desc)));

        TextView more = Ui.button(this, "مشاركة لتطبيق تاني", false, v -> share(uri, title, desc, null));
        Ui.margins(this, more, 0, 14, 0, 0);
        col.addView(more);
        setContentView(sv);
        Fonts.follow(sv);
        Scroll.keep(sv, "autoReady");
    }

    private LinearLayout section(String h, String body) {
        LinearLayout c = Ui.col(this);
        c.addView(Ui.text(this, h, 14, Ui.GOLD, true));
        TextView t = Ui.text(this, body == null ? "" : body, 14, Ui.TXT, false);
        t.setTextIsSelectable(true);
        c.addView(t);
        Ui.margins(this, c, 0, 18, 0, 6);
        return c;
    }

    private void copy(String what, String s) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText(what, s));
        Toast.makeText(this, "اتنسخ " + what, Toast.LENGTH_SHORT).show();
    }

    private void toYouTube(Uri uri, String title, String desc) {
        // YouTube fills the title from EXTRA_TITLE/EXTRA_SUBJECT; the description goes on the clipboard to paste
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("الوصف", desc));
        try {
            share(uri, title, desc, "com.google.android.youtube");
            Toast.makeText(this, "الوصف اتنسخ — الصقه في يوتيوب", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            share(uri, title, desc, null);
        }
    }

    private void share(Uri uri, String title, String desc, String pkg) {
        Intent s = new Intent(Intent.ACTION_SEND)
                .setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_TITLE, title)
                .putExtra(Intent.EXTRA_SUBJECT, title)
                .putExtra(Intent.EXTRA_TEXT, desc)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (pkg != null) startActivity(s.setPackage(pkg));
        else startActivity(Intent.createChooser(s, "مشاركة"));
    }
}
