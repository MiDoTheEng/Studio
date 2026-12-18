package app.studio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * Makes one auto video in the background, then tells you it's ready (tap → open it in YouTube). It runs only while
 * that video is being made, then stops; the next one is a single alarm.
 */
public class AutoService extends Service {
    static final String CH_WORK = "auto_work", CH_READY = "auto_ready";
    private volatile boolean busy;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        channels(this);
        Notification n = new Notification.Builder(this, CH_WORK)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Studio بيعمل فيديو لوحده…")
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(77, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(77, n);
        if (busy || i == null) { if (!busy) stopSelf(); return START_NOT_STICKY; }
        busy = true;
        String jobId = i.getStringExtra("job");
        long slot = i.getLongExtra("slot", 0);
        int attempt = i.getIntExtra("attempt", 0);
        new Thread(() -> {
            PowerManager.WakeLock wl = ((PowerManager) getSystemService(POWER_SERVICE))
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "studio:auto");
            wl.acquire(25 * 60_000L);
            try {
                run(jobId, slot, attempt);
            } finally {
                if (wl.isHeld()) wl.release();
                Auto.schedule(this);
                busy = false;
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
        }).start();
        return START_NOT_STICKY;
    }

    private void run(String jobId, long slot, int attempt) {
        Auto.Job j = jobId == null ? null : Auto.find(this, jobId);
        if (j == null || !j.on) return;
        // only with internet, and not on a nearly empty battery (it tries again in 15 minutes, up to 4 times)
        if (!online() || (!charging() && battery() < 20)) {
            if (attempt < 4) Auto.retry(this, jobId, slot, attempt + 1);
            else notifyText(j.name() + ": ماتعملش", online() ? "البطارية كانت قليلة." : "مكانش فيه إنترنت.");
            return;
        }
        try {
            String[] r = Auto.make(this, j);
            notifyReady(j, r[0], r[1], r[2], slot);
        } catch (Throwable e) {
            if (attempt < 2) Auto.retry(this, jobId, slot, attempt + 1);
            else notifyText(j.name() + ": ماتعملش", String.valueOf(e.getMessage()));
        }
    }

    private boolean online() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private boolean charging() {
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int s = b == null ? -1 : b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        return s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL;
    }

    private int battery() {
        BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    }

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH_WORK, "بيعمل فيديو", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(CH_READY, "الفيديو جاهز", NotificationManager.IMPORTANCE_HIGH));
    }

    private void notifyReady(Auto.Job j, String uri, String title, String desc, long slot) {
        Intent open = new Intent(this, AutoReadyActivity.class)
                .putExtra("uri", uri).putExtra("title", title).putExtra("desc", desc).putExtra("name", j.name())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        int id = (int) (System.currentTimeMillis() & 0xFFFFFF);
        PendingIntent pi = PendingIntent.getActivity(this, id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String when = slot > 0 ? " — ميعاد نشره " + new java.text.SimpleDateFormat("h:mm a", new java.util.Locale("ar")).format(new java.util.Date(slot)) : "";
        Notification n = new Notification.Builder(this, CH_READY)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle("الفيديو جاهز: " + j.name() + when)
                .setContentText(title)
                .setStyle(new Notification.BigTextStyle().bigText(title + "\nاضغط عشان تفتحه في يوتيوب وتنشره."))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        getSystemService(NotificationManager.class).notify(id, n);
    }

    private void notifyText(String t, String body) {
        Notification n = new Notification.Builder(this, CH_READY)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(t)
                .setContentText(body)
                .setAutoCancel(true)
                .build();
        getSystemService(NotificationManager.class).notify((int) (System.currentTimeMillis() & 0xFFFFFF), n);
    }
}
