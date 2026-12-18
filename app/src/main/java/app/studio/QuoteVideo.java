package app.studio;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Renders a quote to a silent 1080p MP4 and saves it to Movies/Studio/Quotes. */
final class QuoteVideo {
    interface Progress { void at(float f); }

    private QuoteVideo() {}

    static Uri make(Context c, QuoteRenderer.Look look, Progress pr) throws Exception {
        Busy.begin(c, "اقتباسات", QuotesActivity.class);
        boolean ok = false;
        try {
            Uri u = make0(c, look, f -> { Busy.progress(c, f); if (pr != null) pr.at(f); });
            ok = true;
            return u;
        } finally {
            Busy.end(c, ok);
        }
    }

    private static Uri make0(Context c, QuoteRenderer.Look look, Progress pr) throws Exception {
        File tmp = new File(c.getCacheDir(), "quote.mp4");
        tmp.delete();
        VideoEncoder enc = VideoEncoder.open(tmp, QuoteRenderer.FPS);
        QuoteRenderer r = null;
        Bitmap frame = null;
        try {
            r = new QuoteRenderer(c, look, enc.width, enc.height);
            frame = Bitmap.createBitmap(enc.width, enc.height, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(frame);
            int n = Math.round(r.duration() * QuoteRenderer.FPS);
            boolean still = look.motion == 2 && look.style != 5;   // moving scenes always move
            for (int i = 0; i < n; i++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                float t = i / (float) QuoteRenderer.FPS;
                // when nothing moves any more, the last frame is simply sent again
                if (!(still && i > 0 && t > 6)) r.draw(cv, t);
                enc.frame(frame, i * 1_000_000_000L / QuoteRenderer.FPS);
                if (pr != null && (i & 7) == 0) pr.at(i / (float) n);
            }
            enc.finish();
        } catch (Exception e) {
            enc.release();
            throw e;
        } finally {
            if (r != null) r.release();
            if (frame != null) frame.recycle();
        }
        Uri u = save(c, tmp);
        tmp.delete();
        return u;
    }

    private static Uri save(Context c, File f) throws Exception {
        String name = "Quote_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Studio/Quotes");
        v.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("مقدرتش أحفظ الفيديو في المعرض.");
        try (InputStream in = new FileInputStream(f); OutputStream out = cr.openOutputStream(uri)) {
            byte[] buf = new byte[1 << 16];
            int k;
            while ((k = in.read(buf)) > 0) out.write(buf, 0, k);
        }
        v.clear();
        v.put(MediaStore.Video.Media.IS_PENDING, 0);
        cr.update(uri, v, null, null);
        return uri;
    }
}
