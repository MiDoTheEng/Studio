package app.studio.desktop;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Renders a quote to a silent 1080p MP4 in Videos\Studio\Quotes. */
final class QuoteVideo {
    interface Progress { void at(float f); }

    static final int WIDTH = 1080, HEIGHT = 1920;

    private QuoteVideo() {}

    static File make(QuoteRenderer.Look look, Progress pr) throws Exception {
        String name = "Quote_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File out = new File(Store.videos("Quotes"), name + ".mp4");
        File tmp = new File(Store.dir("work"), "quote.mp4");
        tmp.delete();
        QuoteRenderer r = new QuoteRenderer(look, WIDTH, HEIGHT);
        Ffmpeg.Writer enc = new Ffmpeg.Writer(tmp, WIDTH, HEIGHT, QuoteRenderer.FPS);
        try {
            BufferedImage frame = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = frame.createGraphics();
            int n = Math.round(r.duration() * QuoteRenderer.FPS);
            boolean still = look.motion == 2 && look.style != 5;   // moving scenes always move
            for (int i = 0; i < n; i++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                float t = i / (float) QuoteRenderer.FPS;
                // when nothing moves any more, the last frame is simply sent again
                if (!(still && i > 0 && t > 6)) r.draw(g, t);
                enc.frame(frame);
                if (pr != null && (i & 3) == 0) pr.at(i / (float) n);
            }
            g.dispose();
            enc.finish();
        } catch (Exception e) {
            enc.cancel();
            throw e;
        } finally {
            r.release();
        }
        java.nio.file.Files.move(tmp.toPath(), out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return out;
    }

    /** A full-size picture of the finished quote (the last frame), e.g. for X. */
    static File picture(QuoteRenderer.Look look) throws Exception {
        QuoteRenderer r = new QuoteRenderer(look, WIDTH, HEIGHT);
        BufferedImage frame = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = frame.createGraphics();
        r.draw(g, r.duration());
        g.dispose();
        r.release();
        String name = "Quote_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".png";
        File f = new File(Store.pictures(), name);
        ImageIO.write(frame, "png", f);
        return f;
    }
}
