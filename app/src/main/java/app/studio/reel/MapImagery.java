package app.studio.reel;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;

/**
 * Satellite pictures for the map. Both sources allow videos that earn money:
 * - NASA Blue Marble (GIBS), for countries and continents;
 * - Sentinel-2 cloudless 2016 by EOX (CC BY 4.0: needs a credit, which Reel adds), for regions, cities and close-ups.
 * One picture per view, kept in the cache, so making the video again downloads nothing.
 */
final class MapImagery {
    private MapImagery() {}

    static final String CREDIT_NASA = "NASA Blue Marble (NASA EOSDIS GIBS)";
    static final String CREDIT_S2 = "Sentinel-2 cloudless - https://s2maps.eu by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2016 & 2017) - CC BY 4.0";
    private static final double EARTH = 40075016.686;

    static final class Shot {
        File file;
        boolean s2;
    }

    /**
     * The picture of a part of the world (x0..x1 may run over the 180° line, but must lie inside one copy of the world).
     * Returns null when there is no connection: the map kept inside the app is used instead.
     */
    static Shot get(Context c, double x0, double y0, double x1, double y1, int w, int h) {
        double kmWide = (x1 - x0) * 40075 * Math.cos(Math.toRadians(MapGeo.lat((y0 + y1) / 2)));
        boolean close = kmWide < 900;   // NASA's picture has 500 m per pixel: closer than this it would be soft
        for (int i = 0; i < 2; i++) {
            boolean s2 = close == (i == 0);
            Shot s = new Shot();
            s.s2 = s2;
            String url = url(s2, x0, y0, x1, y1, w, h);
            File dir = new File(c.getCacheDir(), "map");
            dir.mkdirs();
            s.file = new File(dir, Util.sha1(url) + ".jpg");
            if (good(s.file)) { s.file.setLastModified(System.currentTimeMillis()); return s; }
            try {
                byte[] b = Net.get(url, 12_000_000);
                File t = new File(dir, Util.sha1(url) + ".part");
                try (FileOutputStream o = new FileOutputStream(t)) { o.write(b); }
                if (good(t) && t.renameTo(s.file)) return s;
                t.delete();
            } catch (Exception ignored) { }
        }
        return null;
    }

    private static String url(boolean s2, double x0, double y0, double x1, double y1, int w, int h) {
        String box = String.format(Locale.US, "%.2f,%.2f,%.2f,%.2f", (x0 - 0.5) * EARTH, (0.5 - y1) * EARTH, (x1 - 0.5) * EARTH, (0.5 - y0) * EARTH);
        return (s2 ? "https://tiles.maps.eox.at/wms?LAYERS=s2cloudless_3857" : "https://gibs.earthdata.nasa.gov/wms/epsg3857/best/wms.cgi?LAYERS=BlueMarble_ShadedRelief_Bathymetry")
                + "&SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap&STYLES=&FORMAT=image/jpeg&SRS=EPSG:3857&WIDTH=" + w + "&HEIGHT=" + h + "&BBOX=" + box;
    }

    /** A real picture (not an error page) that isn't one flat colour. */
    private static boolean good(File f) {
        if (!f.exists() || f.length() < 2500) return false;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        return o.outWidth > 0;
    }

    static Bitmap load(File f) {
        return BitmapFactory.decodeFile(f.getAbsolutePath());
    }

    /** Keeps the saved map pictures under 150 MB: the ones used longest ago go first. */
    static void trim(Context c) {
        File[] fs = new File(c.getCacheDir(), "map").listFiles();
        if (fs == null) return;
        java.util.Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        long sum = 0;
        for (File f : fs) { sum += f.length(); if (sum > 150_000_000L) f.delete(); }
    }
}
