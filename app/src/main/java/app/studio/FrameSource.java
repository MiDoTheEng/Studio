package app.studio;

import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;

import java.io.File;
import java.util.List;

/**
 * The frames of a background clip, asked for in time order. They are decoded a few at a time (one pass per batch),
 * which is much faster than asking for each frame on its own. A clip shorter than the quote video starts over.
 */
final class FrameSource {
    private final MediaMetadataRetriever mr = new MediaMetadataRetriever();
    final int count, width, height;
    final float fps;
    private int batchStart = -1;
    private List<Bitmap> batch;
    private static final int BATCH = 8;

    FrameSource(File f) throws Exception {
        mr.setDataSource(f.getPath());
        String n = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT);
        String d = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
        int rot = parse(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
        int w = parse(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
        int h = parse(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
        count = Math.max(1, parse(n));
        float dur = Math.max(0.5f, parse(d) / 1000f);
        fps = count / dur;
        width = rot == 90 || rot == 270 ? h : w;
        height = rot == 90 || rot == 270 ? w : h;
    }

    private static int parse(String s) {
        try { return s == null ? 0 : Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    private int index(float t) {
        int i = (int) (t * fps);
        return Math.max(0, i % count);
    }

    /** The frame at t seconds (the bitmap belongs to the source: don't recycle it). */
    Bitmap at(float t) {
        int i = index(t);
        if (batch == null || i < batchStart || i >= batchStart + batch.size()) {
            if (batch != null) for (Bitmap b : batch) if (b != null) b.recycle();
            batch = null;
            int n = Math.min(BATCH, count - i);
            try {
                MediaMetadataRetriever.BitmapParams bp = new MediaMetadataRetriever.BitmapParams();
                bp.setPreferredConfig(Bitmap.Config.ARGB_8888);
                batch = mr.getFramesAtIndex(i, n, bp);
                batchStart = i;
            } catch (Exception e) {
                batch = null;
            }
            if (batch == null || batch.isEmpty()) {   // some files refuse frame lists: one frame by time instead
                Bitmap one = mr.getFrameAtTime((long) (t % (count / fps) * 1_000_000), MediaMetadataRetriever.OPTION_CLOSEST);
                batch = new java.util.ArrayList<>();
                batch.add(one);
                batchStart = i;
            }
        }
        return batch.get(Math.min(batch.size() - 1, i - batchStart));
    }

    /** One frame for a still (preview, colour check) without disturbing the sequence. */
    Bitmap still(float t) {
        try {
            return mr.getFrameAtIndex(index(t));
        } catch (Exception e) {
            return mr.getFrameAtTime((long) (t * 1_000_000), MediaMetadataRetriever.OPTION_CLOSEST);
        }
    }

    void release() {
        if (batch != null) for (Bitmap b : batch) if (b != null) b.recycle();
        batch = null;
        try { mr.release(); } catch (Exception ignored) { }
    }
}
