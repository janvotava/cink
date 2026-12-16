package cz.cink.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * For a forgotten PIN: adb shell am broadcast -n cz.cink.app/.PinResetReceiver
 * The manifest lets only holders of the DUMP permission call it, which means adb and the system.
 */
public final class PinResetReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Pin.clear(c);
    }
}
