package app.studio;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Auto mode: at the times you set, Studio makes a video by itself (topic, script, picture, title, description) a
 * little before posting time and tells you it's ready — you open it straight in YouTube, add a sound there if you like,
 * and post. One alarm at a time and no service running in between, so it costs no battery while waiting.
 */
public final class Auto {
    /** What a job makes. */
    static final String[] KINDS = {"quotes_ar", "quotes_en", "reel_ar", "reel_en", "kora_stats", "kora_quiz", "bayt_poetry", "bayt_quran"};
    static final String[] KIND_NAMES = {"اقتباس عربي", "اقتباس إنجليزي", "Reel عربي", "Reel إنجليزي", "كورة: أرقام",
            "كورة: كويز", "بيت: شعر", "بيت: قرآن"};

    static final class Job {
        String id = String.valueOf(System.currentTimeMillis()), kind = "quotes_ar";
        List<String> times = new ArrayList<>();   // "HH:mm", posting times
        int lead = 30;                            // make it this many minutes before posting time
        boolean on = true;

        JSONObject json() {
            try { return new JSONObject().put("id", id).put("kind", kind).put("times", new JSONArray(times)).put("lead", lead).put("on", on); }
            catch (Exception e) { return new JSONObject(); }
        }

        static Job from(JSONObject o) {
            Job j = new Job();
            j.id = o.optString("id", j.id);
            j.kind = o.optString("kind", j.kind);
            JSONArray t = o.optJSONArray("times");
            if (t != null) for (int i = 0; i < t.length(); i++) j.times.add(t.optString(i));
            j.lead = o.optInt("lead", 30);
            j.on = o.optBoolean("on", true);
            return j;
        }

        String name() {
            for (int i = 0; i < KINDS.length; i++) if (KINDS[i].equals(kind)) return KIND_NAMES[i];
            return kind;
        }
    }

    private Auto() {}

    static List<Job> jobs(Context c) {
        List<Job> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.s(c, "auto_jobs", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Job.from(a.getJSONObject(i)));
        } catch (Exception ignored) { }
        return out;
    }

    static void save(Context c, List<Job> jobs) {
        JSONArray a = new JSONArray();
        for (Job j : jobs) a.put(j.json());
        Prefs.put(c, "auto_jobs", a.toString());
        schedule(c);
    }

    static Job find(Context c, String id) {
        for (Job j : jobs(c)) if (j.id.equals(id)) return j;
        return null;
    }

    /** The next moment a video has to be made: {fire time ms, posting time ms}, with its job; null = nothing to do. */
    static Object[] next(Context c, long after) {
        long best = Long.MAX_VALUE, bestSlot = 0;
        Job bestJob = null;
        for (Job j : jobs(c)) {
            if (!j.on) continue;
            for (String t : j.times) {
                String[] hm = t.split(":");
                int h, m;
                try { h = Integer.parseInt(hm[0]); m = Integer.parseInt(hm[1]); } catch (Exception e) { continue; }
                Calendar cal = Calendar.getInstance();
                cal.set(Calendar.HOUR_OF_DAY, h);
                cal.set(Calendar.MINUTE, m);
                cal.set(Calendar.SECOND, 0);
                cal.set(Calendar.MILLISECOND, 0);
                for (int d = 0; d < 3; d++) {
                    long slot = cal.getTimeInMillis();
                    long fire = slot - j.lead * 60_000L;
                    if (fire > after) {
                        if (fire < best) { best = fire; bestSlot = slot; bestJob = j; }
                        break;
                    }
                    cal.add(Calendar.DAY_OF_YEAR, 1);
                }
            }
        }
        return bestJob == null ? null : new Object[]{best, bestSlot, bestJob};
    }

    /** Arms one alarm for the next job (and nothing else). */
    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        Intent i = new Intent(c, AutoReceiver.class).setAction("app.studio.AUTO_RUN");
        PendingIntent old = PendingIntent.getBroadcast(c, 41, i, PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (old != null) { am.cancel(old); old.cancel(); }
        Object[] n = next(c, System.currentTimeMillis() + 30_000);
        if (n == null) return;
        Job j = (Job) n[2];
        i.putExtra("job", j.id).putExtra("slot", (long) n[1]);
        PendingIntent pi = PendingIntent.getBroadcast(c, 41, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        set(am, (long) n[0], pi);
    }

    /** A retry a little later (no internet, low battery). */
    static void retry(Context c, String jobId, long slot, int attempt) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        Intent i = new Intent(c, AutoReceiver.class).setAction("app.studio.AUTO_RUN")
                .putExtra("job", jobId).putExtra("slot", slot).putExtra("attempt", attempt);
        PendingIntent pi = PendingIntent.getBroadcast(c, 42, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        set(am, System.currentTimeMillis() + 15 * 60_000L, pi);
    }

    private static void set(AlarmManager am, long at, PendingIntent pi) {
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    /** Makes the video for a job, with no screens. Returns {uri, title, description}. */
    static String[] make(Context c, Job j) throws Exception {
        LayoutEditor.AUTO.set(true);   // never stop to ask where things go: use what you saved
        try {
            switch (j.kind) {
                case "quotes_ar": return QuoteAuto.make(c, "ar");
                case "quotes_en": return QuoteAuto.make(c, "en");
                case "reel_ar": return app.studio.reel.AutoMake.make(c, "ar");
                case "reel_en": return app.studio.reel.AutoMake.make(c, "en");
                case "kora_stats": return app.studio.kora.AutoMake.make(c, "stats");
                case "kora_quiz": return app.studio.kora.AutoMake.make(c, "quiz");
                case "bayt_quran": return app.studio.bayt.AutoMake.make(c, "quran");
                default: return app.studio.bayt.AutoMake.make(c, "poetry");
            }
        } finally {
            LayoutEditor.AUTO.set(false);
        }
    }
}
