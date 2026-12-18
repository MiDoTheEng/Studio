package app.studio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart, time change or update: arm the next auto video again. */
public class AutoBoot extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) { Auto.schedule(c); }
}
