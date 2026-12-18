package app.studio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The alarm went off (time to make a video), or the phone restarted (arm the next alarm again). */
public class AutoReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (!"app.studio.AUTO_RUN".equals(i.getAction())) { Auto.schedule(c); return; }
        Intent s = new Intent(c, AutoService.class).putExtras(i);
        try { c.startForegroundService(s); } catch (Exception e) { Auto.schedule(c); }
    }
}
