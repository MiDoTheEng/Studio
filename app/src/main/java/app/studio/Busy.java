package app.studio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.concurrent.locks.ReentrantLock;

/**
 * Keeps Studio working while a video is being made, even if you leave the app or turn the screen off: one
 * notification with a progress bar while it works, a "ready" one when it's done. Videos are made one at a time
 * (two at once would run the phone out of memory and stop the app); the next one waits its turn.
 */
public class Busy extends Service {
    private static final String CH = "busy", CH_DONE = "busy_done";
    private static final int ID = 78;
    private static final ReentrantLock ONE = new ReentrantLock(true);
    private static int count;
    static volatile String label = "";
    private static volatile float lastP = -1;
    private static Class<?> screen = HubActivity.class;
    private static long lastUpdate;
    private static PowerManager.WakeLock lock;
    private static Busy self;
    private static boolean stopWanted;

    /** A video starts; waits here while another one is being made. */
    public static void begin(Context c, String what, Class<?> from) throws InterruptedException {
        Context a = c.getApplicationContext();
        if (ONE.isLocked() && !ONE.isHeldByCurrentThread()) {
            label = what + " (مستني دوره)";
            refresh(a);
        }
        ONE.lockInterruptibly();
        synchronized (Busy.class) {
            count++;
            label = what;
            lastP = -1;
            if (from != null && !AutoService.running) screen = from;
            if (lock == null) lock = ((PowerManager) a.getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "studio:busy");
            if (!lock.isHeld()) lock.acquire(3 * 60 * 60_000L);
            stopWanted = false;
            // the auto service already keeps Studio alive and shows the progress
            if (!AutoService.running && self == null) {
                try { a.startForegroundService(new Intent(a, Busy.class)); } catch (Exception ignored) { }
            }
        }
        refresh(a);
    }

    /** Progress 0..1 (the notification is updated at most twice a second). */
    public static void progress(Context c, float p) {
        if (count == 0) return;
        lastP = p;
        long now = SystemClock.uptimeMillis();
        if (now - lastUpdate < 500 && p < 0.999f) return;
        lastUpdate = now;
        refresh(c);
    }

    /** Redraws the working notification (the auto service's while it runs, else this one's). */
    static void refresh(Context c) {
        Context a = c.getApplicationContext();
        int id = AutoService.running ? AutoService.ID : ID;
        if (!AutoService.running && count == 0) return;
        try { a.getSystemService(NotificationManager.class).notify(id, build(a, lastP)); } catch (Exception ignored) { }
    }

    /** The video is done (ok = saved). */
    public static void end(Context c, boolean ok) {
        Context a = c.getApplicationContext();
        synchronized (Busy.class) {
            count = Math.max(0, count - 1);
            lastP = -1;
            if (count == 0) {
                if (lock != null && lock.isHeld()) lock.release();
                stopWanted = true;
                if (self != null) self.quit();   // (if it hasn't started yet, it stops itself once it has)
                if (ok && !App.visible && !AutoService.running) {   // you left the app: tell you it's ready
                    Notification n = new Notification.Builder(a, CH_DONE)
                            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                            .setContentTitle("الفيديو جاهز ✓")
                            .setContentText(label + " — اضغط عشان ترجع له")
                            .setContentIntent(open(a))
                            .setAutoCancel(true)
                            .build();
                    try { a.getSystemService(NotificationManager.class).notify(ID + 1, n); } catch (Exception ignored) { }
                }
            }
        }
        if (ONE.isHeldByCurrentThread()) ONE.unlock();
    }

    private static PendingIntent open(Context a) {
        Intent i = AutoService.running ? new Intent(a, AutoActivity.class) : new Intent(a, screen);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(a, 78, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static Notification build(Context a, float p) {
        NotificationManager nm = a.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "بيعمل فيديو", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(CH_DONE, "الفيديو خلص", NotificationManager.IMPORTANCE_HIGH));
        boolean auto = AutoService.running;
        String title = label.isEmpty() ? "Studio بيعمل فيديو…" : "بيعمل فيديو: " + label;
        if (auto && AutoService.total > 1)
            title += "  (" + Math.min(AutoService.total, AutoService.done + 1) + " من " + AutoService.total + ")";
        String text = (p >= 0 ? Math.round(p * 100) + "٪ — " : "") + "تقدر تقفل الشاشة أو تروح لأي تطبيق، هيكمّل";
        Notification.Builder b = new Notification.Builder(a, auto ? AutoService.CH_WORK : CH)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open(a));
        if (p >= 0) b.setProgress(100, Math.round(p * 100), false);
        else b.setProgress(0, 0, true);
        return b.build();
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        startForeground(ID, build(this, lastP), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        synchronized (Busy.class) {
            self = this;
            if (stopWanted || count == 0) quit();
        }
        return START_NOT_STICKY;
    }

    private void quit() {
        self = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (self == this) self = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
