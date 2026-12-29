package app.studio;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

/** Knows whether you're looking at Studio (so "ready" notifications only come when you've left). */
public class App extends Application {
    static volatile boolean visible;
    private int started;

    @Override
    public void onCreate() {
        super.onCreate();
        Skin.load(this);
        Ui.colours();
        // if Studio ever stops, keep what happened so it can be shown (and copied) next time
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                java.io.StringWriter sw = new java.io.StringWriter();
                e.printStackTrace(new java.io.PrintWriter(sw));
                String s = sw.toString();
                Prefs.p(this).edit().putString("crash", (t.getName() + "\n" + s).substring(0, Math.min(6000, s.length() + t.getName().length() + 1))).commit();
            } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        });
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(Activity a) { started++; visible = true; }
            @Override public void onActivityStopped(Activity a) { started = Math.max(0, started - 1); visible = started > 0; }
            @Override public void onActivityPreCreated(Activity a, Bundle b) { if (!(a instanceof app.studio.slot.MainActivity)) Skin.dress(a); }
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityResumed(Activity a) { }
            @Override public void onActivityPaused(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
    }
}
