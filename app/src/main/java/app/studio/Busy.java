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

/**
 * Keeps Studio working while a video is being made, even if you leave the app or turn the screen off: a quiet
 * notification with the progress while it works, a "ready" one when it's done. It runs only during the work.
 */
public class Busy extends Service {
    private static final String CH = "busy", CH_DONE = "busy_done";
    private static final int ID = 78;
    private static int count;
    private static String label = "";
    private static Class<?> screen = HubActivity.class;
    private static long lastUpdate;
    private static PowerManager.WakeLock lock;

    /** A video starts (call from the worker thread or the screen). */
    public static synchronized void begin(Context c, String what, Class<?> from) {
        Context a = c.getApplicationContext();
        count++;
        label = what;
        if (from != null) screen = from;
        if (lock == null) lock = ((PowerManager) a.getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "studio:busy");
        if (!lock.isHeld()) lock.acquire(3 * 60 * 60_000L);
        try { a.startForegroundService(new Intent(a, Busy.class)); } catch (Exception ignored) { }   // the work goes on either way
    }

    /** Progress 0..1 (updated at most twice a second). */
    public static void progress(Context c, float p) {
        if (count == 0) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastUpdate < 500 && p < 0.999f) return;
        lastUpdate = now;
        Context a = c.getApplicationContext();
        try { a.getSystemService(NotificationManager.class).notify(ID, build(a, p)); } catch (Exception ignored) { }
    }

    /** The video is done (ok = saved). */
    public static synchronized void end(Context c, boolean ok) {
        Context a = c.getApplicationContext();
        count = Math.max(0, count - 1);
        if (count > 0) return;
        a.stopService(new Intent(a, Busy.class));
        if (lock != null && lock.isHeld()) lock.release();
        if (ok && !App.visible) {   // you left the app: tell you it's ready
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

    private static PendingIntent open(Context a) {
        Intent i = new Intent(a, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(a, 78, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static Notification build(Context a, float p) {
        NotificationManager nm = a.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "بيعمل فيديو", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(CH_DONE, "الفيديو خلص", NotificationManager.IMPORTANCE_HIGH));
        Notification.Builder b = new Notification.Builder(a, CH)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("بيعمل فيديو: " + label)
                .setContentText("تقدر تقفل الشاشة أو تروح لأي تطبيق — هيكمّل")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open(a));
        if (p >= 0) b.setProgress(100, Math.round(p * 100), false);
        else b.setProgress(0, 0, true);
        return b.build();
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        Notification n = build(this, -1);
        try {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } catch (Exception e) {
            stopSelf();
        }
        synchronized (Busy.class) { if (count == 0) stopSelf(); }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
