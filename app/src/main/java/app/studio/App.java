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
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(Activity a) { started++; visible = true; }
            @Override public void onActivityStopped(Activity a) { started = Math.max(0, started - 1); visible = started > 0; }
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityResumed(Activity a) { }
            @Override public void onActivityPaused(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
    }
}
