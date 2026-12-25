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
import android.os.IBinder;
import android.os.PowerManager;

import java.util.ArrayDeque;

/**
 * Makes auto videos in the background, ONE AT A TIME: pressing "now" on several jobs puts them in a queue
 * (the notification shows "1 of 3" and a progress bar). When each is done you get "الفيديو جاهز".
 * It runs only while there's work, then stops; the next scheduled one is a single alarm.
 */
public class AutoService extends Service {
    static final String CH_WORK = "auto_work", CH_READY = "auto_ready";
    static final int ID = 77;
    static volatile boolean running;
    private static final ArrayDeque<Intent> queue = new ArrayDeque<>();
    static volatile int done, total;   // for "1 of 3"
    private Thread worker;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        channels(this);
        running = true;
        // always go foreground first (Android requires it within seconds of the start)
        startForeground(ID, Busy.build(this, -1), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        synchronized (queue) {
            if (i != null && i.getStringExtra("job") != null) { queue.add(i); total++; }
            if (worker == null) {
                if (queue.isEmpty()) { finish(); return START_NOT_STICKY; }
                worker = new Thread(this::loop, "studio-auto");
                worker.start();
            }
        }
        Busy.refresh(this);
        return START_NOT_STICKY;
    }

    private void loop() {
        PowerManager.WakeLock wl = ((PowerManager) getSystemService(POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "studio:auto");
        wl.acquire(3 * 60 * 60_000L);
        try {
            while (true) {
                Intent i;
                synchronized (queue) {
                    i = queue.poll();
                    if (i == null) { worker = null; break; }
                }
                try {
                    run(i.getStringExtra("job"), i.getLongExtra("slot", 0), i.getIntExtra("attempt", 0));
                } catch (Throwable e) {
                    notifyText("Studio: ماتعملش", String.valueOf(e.getMessage()));
                }
                done++;
                Busy.refresh(this);
            }
        } finally {
            if (wl.isHeld()) wl.release();
            Auto.schedule(this);
            finish();
        }
    }

    private void finish() {
        running = false;
        done = 0;
        total = 0;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void run(String jobId, long slot, int attempt) {
        Auto.Job j = jobId == null ? null : Auto.find(this, jobId);
        if (j == null) return;
        if (slot > 0 && !j.on) return;   // a scheduled run of a job you switched off
        Busy.label = j.name();
        Busy.refresh(this);
        // only with internet, and not on a nearly empty battery (tries again in 15 minutes, up to 4 times)
        if (!online() || (!charging() && battery() < 20)) {
            if (attempt < 4 && slot > 0) Auto.retry(this, jobId, slot, attempt + 1);
            else notifyText(j.name() + ": ماتعملش", online() ? "البطارية كانت قليلة." : "مفيش إنترنت.");
            return;
        }
        try {
            String[] r = Auto.make(this, j);
            notifyReady(j, r[0], r[1], r[2], slot);
        } catch (Throwable e) {
            if (attempt < 2 && slot > 0) Auto.retry(this, jobId, slot, attempt + 1);
            else notifyText(j.name() + ": ماتعملش", String.valueOf(e.getMessage()));
        }
    }

    private boolean online() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return true;   // can't tell: just try (a failed download is reported anyway)
        }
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
        int id = (int) (System.nanoTime() & 0xFFFFFF) + 1000;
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
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .build();
        getSystemService(NotificationManager.class).notify((int) (System.nanoTime() & 0xFFFFFF) + 1000, n);
    }
}
