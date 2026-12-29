package app.studio;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.concurrent.CountDownLatch;

/**
 * The "place things" screen: the exact frame of the video, the words as one piece you drag anywhere, the picture you
 * drag to choose what shows, pinch to zoom, and a line under it you drag to set how much of the screen it covers.
 * Everything moves under the finger at once (the frame is only composed, not re-rendered).
 */
public final class LayoutEditor {
    private LayoutEditor() {}

    public interface Done { void on(Layout l); }

    // ------------------------------------------------------------------ the gate used by video makers

    private static WeakReference<Activity> current = new WeakReference<>(null);

    /** True on a thread making a video in auto mode: never stop to ask, use the saved layout. */
    public static final ThreadLocal<Boolean> AUTO = ThreadLocal.withInitial(() -> false);

    /** A section screen tells the gate it is in front (so the editor can open over it). */
    public static void attach(Activity a) { current = new WeakReference<>(a); }

    public static void detach(Activity a) { if (current.get() == a) current = new WeakReference<>(null); }

    /**
     * Called by a video maker (background thread) just before it renders: shows the editor and waits for "تمام".
     * Returns the layout to use (the saved one if the screen isn't open or asking is turned off).
     */
    public static Layout ask(Context ctx, String section, String title, Bitmap bg, Bitmap fg, int W, int H) {
        Layout saved = Layout.load(ctx, section);
        Activity a = current.get();
        if (a == null || a.isFinishing() || !Layout.askEachTime(ctx, section)) return saved;
        final Layout[] out = {saved};
        CountDownLatch done = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                show(a, title, bg, fg, W, H, saved, section, l -> { out[0] = l; done.countDown(); });
            } catch (Exception e) {
                done.countDown();
            }
        });
        try { done.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return out[0];
    }

    /** Draws one layer of a video frame: 1 = background only, 2 = words only (on a clear canvas). */
    public interface PartDrawer { void draw(int part, Canvas c); }

    /**
     * For a video maker, just before rendering: shows the frame so you can place things (when asking is on and the
     * section is open), saves your choice, and returns the layout to render with.
     */
    public static Layout forVideo(Context c, String section, int W, int H, PartDrawer d) {
        Layout saved = Layout.load(c, section);
        Activity a = current.get();
        if (AUTO.get() || a == null || a.isFinishing() || !Layout.askEachTime(c, section)) return saved;
        Bitmap bg = null, fg = null;
        try {
            bg = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            bg.eraseColor(0xFF000000);
            d.draw(1, new Canvas(bg));
            fg = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            d.draw(2, new Canvas(fg));
            return ask(c, section, "رتّب أماكن الكلام والصورة", bg, fg, W, H);
        } catch (Throwable e) {
            return saved;
        }
    }

    // ------------------------------------------------------------------ the screen

    public static void show(Activity a, String title, Bitmap bg, Bitmap fg, int W, int H, Layout start, String section, Done done) {
        Dialog d = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = Ui.col(a);
        root.setBackground(Skin.page());
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = Ui.dp(a, 14);
        root.setPadding(p, p, p, p);

        root.addView(Ui.text(a, title, 18, Ui.TXT, true));
        TextView hint = Ui.text(a, "", 12, Ui.MUTE, false);
        root.addView(hint);

        Layout L = start.copy();
        EditView ev = new EditView(a, bg, fg, W, H, L);
        LinearLayout.LayoutParams evl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        evl.topMargin = Ui.dp(a, 8);
        evl.bottomMargin = Ui.dp(a, 8);
        root.addView(ev, evl);

        LinearLayout modes = Ui.row(a);
        modes.setGravity(Gravity.CENTER);
        TextView mt = Ui.chip(a, "حرّك الكلام", true, null), mp = Ui.chip(a, "حرّك الصورة", false, null);
        Runnable setHint = () -> hint.setText(ev.textMode
                ? "اسحب بصباعك: الكلام كله بيتحرك مع بعض لأي مكان. الخط الدهبي: اسحبه لفوق أو لتحت عشان تحدد الصورة تاخد قد إيه من الشاشة."
                : "اسحب الصورة بصباع لأي ناحية (بتقرّب شوية لوحدها عشان يبقى فيه مكان تتحرك فيه)، وقرّب أو بعّد بصباعين. الخط الدهبي: قد إيه الصورة تاخد من الشاشة.");
        mt.setOnClickListener(v -> { ev.textMode = true; Ui.setChip(a, mt, true); Ui.setChip(a, mp, false); setHint.run(); });
        mp.setOnClickListener(v -> { ev.textMode = false; Ui.setChip(a, mt, false); Ui.setChip(a, mp, true); setHint.run(); });
        modes.addView(mt);
        modes.addView(mp);
        TextView reset = Ui.chip(a, "رجّع زي الأول", false, v -> { L.dx = L.dy = L.panX = L.panY = 0; L.area = L.zoom = 1; ev.invalidate(); });
        modes.addView(reset);
        root.addView(modes);
        setHint.run();

        LinearLayout ask = Ui.row(a);
        boolean[] askOn = {section == null || Layout.askEachTime(a, section)};
        TextView askChip = Ui.chip(a, "افتح الشاشة دي قبل كل فيديو", askOn[0], null);
        askChip.setOnClickListener(v -> { askOn[0] = !askOn[0]; Ui.setChip(a, askChip, askOn[0]); });
        if (section != null) ask.addView(askChip);
        root.addView(ask);
        Ui.margins(a, ask, 0, 8, 0, 0);

        TextView ok = Ui.button(a, "تمام — اعمل الفيديو كده", true, v -> {
            if (section != null) {
                L.save(a, section);
                Layout.setAskEachTime(a, section, askOn[0]);
            }
            d.dismiss();
        });
        root.addView(ok);
        Ui.margins(a, ok, 0, 10, 0, 0);

        final boolean[] sent = {false};
        d.setOnDismissListener(x -> { if (!sent[0]) { sent[0] = true; done.on(L); } });
        d.setContentView(root);
        d.show();
    }

    /** The live frame: blurred fill, picture in its area, the words on top; all composed, nothing re-rendered. */
    private static final class EditView extends View {
        final Bitmap bg, fg;
        final int W, H;
        final Layout L;
        boolean textMode = true;
        private Bitmap frame;
        private final Paint fp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF dst = new RectF();
        private final ScaleGestureDetector scale;
        private float lx, ly;
        private boolean onHandle, scaling;

        EditView(Context c, Bitmap bg, Bitmap fg, int w, int h, Layout l) {
            super(c);
            this.bg = bg;
            this.fg = fg;
            W = w;
            H = h;
            L = l;
            line.setColor(Ui.GOLD);
            line.setStrokeWidth(Ui.dp(c, 2));
            line.setPathEffect(new DashPathEffect(new float[]{Ui.dp(c, 8), Ui.dp(c, 6)}, 0));
            scale = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    L.zoom = Math.max(1f, Math.min(3f, L.zoom * d.getScaleFactor()));
                    invalidate();
                    return true;
                }
            });
        }

        private float k() { return dst.width() / W; }   // view pixels per frame pixel

        @Override protected void onDraw(Canvas c) {
            float vw = getWidth(), vh = getHeight();
            float s = Math.min(vw / W, vh / H);
            dst.set((vw - W * s) / 2, (vh - H * s) / 2, (vw + W * s) / 2, (vh + H * s) / 2);
            // compose at a light size for a smooth drag
            int fw = Math.max(2, Math.round(dst.width())), fh = Math.max(2, Math.round(dst.height()));
            if (frame == null || frame.getWidth() != fw || frame.getHeight() != fh) frame = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888);
            Canvas fc = new Canvas(frame);
            fc.save();
            fc.scale(fw / (float) W, fh / (float) H);
            if (L.plainPicture()) fc.drawBitmap(bg, 0, 0, fp);
            else Layout.compose(fc, bg, L, W, H, null);
            fc.save();
            Layout.applyText(fc, L, W / 1080f);
            fc.drawBitmap(fg, 0, 0, fp);
            fc.restore();
            fc.restore();
            c.drawBitmap(frame, dst.left, dst.top, fp);
            // the line under the picture (drag it)
            float y = dst.top + dst.height() * L.area;
            float hy = Math.min(dst.bottom - Ui.dp(getContext(), 2), y);
            c.drawLine(dst.left, hy, dst.right, hy, line);
            Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
            knob.setColor(Ui.GOLD);
            c.drawRoundRect(new RectF(dst.centerX() - Ui.dp(getContext(), 22), hy - Ui.dp(getContext(), 5),
                    dst.centerX() + Ui.dp(getContext(), 22), hy + Ui.dp(getContext(), 5)), 20, 20, knob);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            scale.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    getParent().requestDisallowInterceptTouchEvent(true);
                    lx = e.getX();
                    ly = e.getY();
                    float hy = dst.top + dst.height() * L.area;
                    onHandle = Math.abs(e.getY() - Math.min(dst.bottom, hy)) < Ui.dp(getContext(), 28);
                    scaling = false;
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN:
                    scaling = true;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (scaling || e.getPointerCount() > 1) { lx = e.getX(); ly = e.getY(); return true; }
                    float ddx = e.getX() - lx, ddy = e.getY() - ly;
                    lx = e.getX();
                    ly = e.getY();
                    if (onHandle) {
                        L.area = Math.max(0.35f, Math.min(1f, (e.getY() - dst.top) / dst.height()));
                    } else if (textMode) {
                        float toUnits = 1080f / (W * k());   // view px → layout units
                        L.dx = Math.max(-1000, Math.min(1000, L.dx + ddx * toUnits));
                        L.dy = Math.max(-1800, Math.min(1800, L.dy + ddy * toUnits));
                    } else {
                        // drag the picture: the part under the finger follows it. At its normal size the picture exactly
                        // fills the frame (nothing to move into), so it comes a little closer first to make room.
                        if (L.zoom < 1.2f) L.zoom = 1.2f;
                        float areaH = H * L.area;
                        float sc = Math.max(W / (float) bg.getWidth(), areaH / (float) bg.getHeight()) * Math.max(1f, L.zoom);
                        float mx = (bg.getWidth() * sc - W) / 2f, my = (bg.getHeight() * sc - areaH) / 2f;
                        if (mx > 1) L.panX = Math.max(-1, Math.min(1, L.panX + ddx / k() / mx));
                        if (my > 1) L.panY = Math.max(-1, Math.min(1, L.panY + ddy / k() / my));
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    getParent().requestDisallowInterceptTouchEvent(false);
                    onHandle = false;
                    return true;
            }
            return true;
        }
    }
}
