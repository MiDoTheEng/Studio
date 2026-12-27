package app.studio.reel;
import android.content.Context;
import android.graphics.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.io.*;
import java.util.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MapFramesTest {
    static File dir = new File(System.getProperty("user.dir"), "../out");
    @Test public void ar() throws Exception { run("ar"); }
    @Test public void en() throws Exception { run("en"); }
    void run(String lang) throws Exception {
        dir.mkdirs();
        Context c = RuntimeEnvironment.getApplication();
        String j = new String(java.nio.file.Files.readAllBytes(new File("src/test/" + lang + ".json").toPath()), "UTF-8");
        Project p = new Project(); p.lang = lang; p.map = true; p.mapSeed = lang.equals("ar") ? 0 : 7;
        Ai.apply(p, new JSONObject(j));
        List<MapShot.Place> all = new ArrayList<>();
        for (Project.Scene s : p.scenes) { all.addAll(s.map.places); all.addAll(s.map.route); }
        PrintWriter log = new PrintWriter(new FileWriter(new File(dir, lang + ".txt")));
        try { log.println("doubt " + MapGeo.verify(all)); } catch (Exception e) { log.println("verify " + e); }
        for (String n : lang.equals("ar") ? new String[]{"بورسعيد", "مضيق هرمز"} : new String[]{"Port Said", "Strait of Hormuz"})
            try { MapShot.Place q = MapGeo.search(n, lang.equals("ar")); log.println(n + " " + (q == null ? "none" : q.lat + "," + q.lon)); } catch (Exception e) { log.println(n + " " + e); }
        for (String n : new String[]{"مصر", "السعودية", "الامارات", "USA", "united kingdom", "فلسطين", "القاهرة"}) log.println(n + "=" + MapGeo.find(c, n));
        p = Project.fromJson(new JSONObject(p.toJson().toString()));
        Timeline tl = Generator.plan(p);
        MapStage m = new MapStage(c, p, tl, p.mapFont(), "@handle");
        log.println("missing pictures " + m.prepare(null) + " credits " + m.credits() + " total " + tl.total);
        Bitmap b = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        Process ff = new ProcessBuilder("ffmpeg", "-y", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", "1080x1920", "-r", "24", "-i", "-", "-vf", "scale=720:-2", "-c:v", "libx264", "-crf", "23", "-preset", "veryfast", "-pix_fmt", "yuv420p", dir + "/" + lang + ".mp4").redirectErrorStream(true).redirectOutput(new File(dir, lang + "-ff.log")).start();
        OutputStream o = ff.getOutputStream();
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocate(1080 * 1920 * 4);
        long t0 = System.nanoTime(), draw = 0; int n = (int) (tl.total * 24);
        for (int f = 0; f < n; f++) {
            long a = System.nanoTime();
            m.draw(k, f / 24.0); m.drawWords(k, f / 24.0);
            draw += System.nanoTime() - a;
            bb.rewind(); b.copyPixelsToBuffer(bb); o.write(bb.array());
        }
        o.close(); ff.waitFor();
        log.println("frames " + n + " draw ms/frame " + draw / 1e6 / n + " wall " + (System.nanoTime() - t0) / 1e9);
        log.close();
        m.release();
    }
}
