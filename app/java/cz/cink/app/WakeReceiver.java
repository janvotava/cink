package cz.cink.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;

/** Restarts sending after boot or an update, when the network comes back and at the planned time. */
public final class WakeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (ConnectivityManager.CONNECTIVITY_ACTION.equals(i.getAction())) {
            NetworkInfo n = ((ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE))
                    .getActiveNetworkInfo();
            if (n == null || !n.isConnected()) return;
            App.db().retryAllNow();
        }
        SendService.start(c);
    }
}
