package app.studio;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Photos of the people who said the quotes, kept inside the app for good: once a photo of a writer is downloaded or
 * chosen, it's always there first, instantly, even offline. The one you used last comes first.
 */
final class AuthorPhotos {
    private static final int MAX = 8;   // per person

    private AuthorPhotos() {}

    private static File dir(Context c, QuoteSource.Quote q) {
        String key = QuoteSource.norm(!q.personEn.isEmpty() ? q.personEn : q.person);
        if (key.isEmpty()) return null;
        return new File(new File(c.getFilesDir(), "authors"), Photos.sha1(key));
    }

    /** Saved photos of this quote's author, the last used first. */
    static List<Photos.Photo> saved(Context c, QuoteSource.Quote q) {
        List<Photos.Photo> out = new ArrayList<>();
        File d = dir(c, q);
        File[] fs = d == null ? null : d.listFiles((x, n) -> n.endsWith(".jpg"));
        if (fs == null) return out;
        Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (File f : fs) {
            Photos.Photo p = new Photos.Photo();
            p.local = Uri.fromFile(f);
            p.saved = true;
            p.person = true;
            String base = f.getName().replace(".jpg", "");
            p.key = read(new File(d, base + ".key"));
            p.credit = read(new File(d, base + ".txt"));
            out.add(p);
        }
        return out;
    }

    static boolean has(Context c, QuoteSource.Quote q) {
        File d = dir(c, q);
        String[] n = d == null ? null : d.list((x, name) -> name.endsWith(".jpg"));
        return n != null && n.length > 0;
    }

    /** Keeps a photo of the author (a downloaded one), or moves an already saved one to the front. */
    static void remember(Context c, QuoteSource.Quote q, Photos.Photo p) {
        try {
            File d = dir(c, q);
            if (d == null) return;
            if (p.saved && p.local != null) {
                new File(p.local.getPath()).setLastModified(System.currentTimeMillis());
                return;
            }
            if (p.local != null || p.full.isEmpty()) return;   // your own uploads are not kept as the author's photo
            File src = Photos.cached(c, p.full);
            if (!src.exists()) return;
            d.mkdirs();
            String key = Photos.sha1(p.key.isEmpty() ? p.full : p.key);
            File dst = new File(d, key + ".jpg");
            if (!dst.exists()) {
                copy(src, dst);
                write(new File(d, key + ".txt"), p.credit);
                write(new File(d, key + ".key"), p.key);
            }
            dst.setLastModified(System.currentTimeMillis());
            File[] fs = d.listFiles((x, n) -> n.endsWith(".jpg"));
            if (fs != null && fs.length > MAX) {
                Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                for (int i = MAX; i < fs.length; i++) {
                    String k = fs[i].getName().replace(".jpg", "");
                    fs[i].delete();
                    new File(d, k + ".txt").delete();
                    new File(d, k + ".key").delete();
                }
            }
        } catch (Exception ignored) { }
    }

    /** Downloads and keeps one portrait of this writer if none is saved yet (used when the library is renewed). */
    static void prefetch(Context c, String nameAr, String nameEn) {
        QuoteSource.Quote q = new QuoteSource.Quote();
        q.person = nameAr.isEmpty() ? nameEn : nameAr;
        q.personEn = nameEn;
        if (has(c, q)) return;
        try {
            List<Photos.Photo> ps = Photos.personPhotos(nameEn.isEmpty() ? nameAr : nameEn, 1);
            if (ps.isEmpty()) return;
            Photos.load(c, ps.get(0).full, 400).recycle();   // downloads it into the cache
            remember(c, q, ps.get(0));
        } catch (Exception ignored) { }
    }

    private static void copy(File a, File b) throws Exception {
        try (InputStream in = new FileInputStream(a); OutputStream o = new FileOutputStream(b)) {
            byte[] buf = new byte[1 << 16];
            int k;
            while ((k = in.read(buf)) > 0) o.write(buf, 0, k);
        }
    }

    private static void write(File f, String s) {
        try (OutputStream o = new FileOutputStream(f)) { o.write((s == null ? "" : s).getBytes(StandardCharsets.UTF_8)); }
        catch (Exception ignored) { }
    }

    private static String read(File f) {
        try (InputStream in = new FileInputStream(f)) { return new String(Net.readAll(in), StandardCharsets.UTF_8); }
        catch (Exception e) { return ""; }
    }
}
