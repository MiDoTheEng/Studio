package app.studio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Save a picture": pick any moment of a finished video with a slider, see it, and save it as a full-quality picture in
 * Pictures/Studio — or send it straight to X. The same window in every section.
 */
public final class Snap {
    private Snap() {}

    /** endFirst: start at the last moment (quotes: all the text is on screen), else at the middle. */
    public static void open(Activity a, Uri video, String section, String text, boolean endFirst) {
        ExecutorService ex = Executors.newSingleThreadExecutor();
        Handler ui = new Handler(Looper.getMainLooper());
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        long durUs;
        try {
            mr.setDataSource(a, video);
            String d = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            durUs = Math.max(1, Long.parseLong(d == null ? "1000" : d)) * 1000L;
        } catch (Exception e) {
            Toast.makeText(a, "مش قادر أفتح الفيديو ده.", Toast.LENGTH_LONG).show();
            try { mr.release(); } catch (Exception ignored) { }
            return;
        }
        final long dur = durUs;
        final long[] at = {endFirst ? Math.max(0, dur - 150_000) : dur / 2};
        final Bitmap[] frame = {null};

        LinearLayout box = Ui.col(a);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(Ui.dp(a, 16), Ui.dp(a, 14), Ui.dp(a, 16), Ui.dp(a, 4));
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackground(Ui.round(a, 0xFF000000, 12));
        iv.setClipToOutline(true);
        int w = Ui.dp(a, 220);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(w, Math.round(w * 16f / 9f));
        il.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(iv, il);
        TextView hint = Ui.text(a, "حرّك عشان تختار اللقطة", 12, Ui.MUTE, false);
        hint.setGravity(Gravity.CENTER);
        box.addView(hint);
        Ui.margins(a, hint, 0, 8, 0, 0);
        SeekBar sb = new SeekBar(a);
        sb.setMax(1000);
        sb.setProgress((int) (at[0] * 1000 / dur));
        sb.setProgressTintList(ColorStateList.valueOf(Ui.GOLD));
        sb.setThumbTintList(ColorStateList.valueOf(Ui.GOLD));
        box.addView(sb);

        // the preview follows the slider; the full-quality picture is taken when you save
        final int[] gen = {0};
        Runnable show = () -> {
            final int g = ++gen[0];
            final long t = at[0];
            ex.execute(() -> {
                if (g != gen[0]) return;
                Bitmap b = grab(mr, t, 540);
                ui.post(() -> { if (g == gen[0] && b != null) iv.setImageBitmap(b); });
            });
        };
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                if (!user) return;
                at[0] = dur * v / 1000;
                show.run();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        show.run();

        AlertDialog d = new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setView(box)
                .setPositiveButton("حفظ", null)
                .setNeutralButton("حفظ وشارك على X", null)
                .setNegativeButton("إلغاء", null)
                .create();
        d.setOnDismissListener(x -> ex.execute(() -> { try { mr.release(); } catch (Exception ignored) { } ex.shutdown(); }));
        d.show();
        d.getWindow().setBackgroundDrawable(Ui.round(a, Ui.CARD, 20));
        View.OnClickListener save = v -> {
            boolean toX = v == d.getButton(AlertDialog.BUTTON_NEUTRAL);
            final long t = at[0];
            ex.execute(() -> {
                Bitmap full = grab(mr, t, 0);
                Uri saved = full == null ? null : store(a, full, section);
                ui.post(() -> {
                    if (saved == null) { Toast.makeText(a, "مقدرتش أحفظ الصورة.", Toast.LENGTH_LONG).show(); return; }
                    Toast.makeText(a, "اتحفظت في Pictures/Studio", Toast.LENGTH_SHORT).show();
                    d.dismiss();
                    if (toX) toX(a, saved, text);
                });
            });
        };
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save);
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(save);
    }

    /** The exact frame at t (closest one); maxW 0 = full size. */
    private static Bitmap grab(MediaMetadataRetriever mr, long tUs, int maxW) {
        try {
            Bitmap b;
            if (maxW > 0) b = mr.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST, maxW, maxW * 2);
            else b = mr.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST);
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    /** Saves to the gallery (Pictures/Studio/<section>) as a high-quality JPEG. */
    static Uri store(Activity a, Bitmap b, String section) {
        String name = "Studio_" + section + "_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg";
        ContentResolver cr = a.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Studio/" + section);
        v.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri u = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (u == null) return null;
        try (OutputStream o = cr.openOutputStream(u)) {
            b.compress(Bitmap.CompressFormat.JPEG, 95, o);
        } catch (Exception e) {
            cr.delete(u, null, null);
            return null;
        }
        v.clear();
        v.put(MediaStore.Images.Media.IS_PENDING, 0);
        cr.update(u, v, null, null);
        return u;
    }

    /** Opens X with the picture (and the text, if any); any other app if X isn't installed. */
    static void toX(Activity a, Uri img, String text) {
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("image/jpeg");
        s.putExtra(Intent.EXTRA_STREAM, img);
        if (text != null && !text.isEmpty()) s.putExtra(Intent.EXTRA_TEXT, text);
        s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent x = new Intent(s).setPackage("com.twitter.android");
        try {
            a.startActivity(x);
        } catch (Exception e) {
            a.startActivity(Intent.createChooser(s, "شارك الصورة"));
        }
    }
}
