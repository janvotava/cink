package cz.cink.app;

import android.app.AlarmManager;
import android.app.IntentService;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import cz.cink.eet.Client;
import cz.cink.eet.Credentials;
import cz.cink.eet.Message;
import cz.cink.eet.Response;

/** Sends waiting sales. IntentService has a single thread, so a sale is never sent twice at once. */
public final class SendService extends IntentService {
    /** Broadcast after every attempt so that open screens can refresh. */
    static final String CHANGED = "cz.cink.app.CHANGED";
    private static final int TIMEOUT_MS = 15_000;
    private static final long MAX_DELAY_MS = 10 * 60_000L;

    private static PowerManager.WakeLock wakeLock;

    public SendService() {
        super("send");
    }

    /** Every start keeps the device awake until its intent is handled, even if the screen is off. */
    static void start(Context c) {
        wakeLock(c).acquire();
        c.startService(new Intent(c, SendService.class));
    }

    private static synchronized PowerManager.WakeLock wakeLock(Context c) {
        if (wakeLock == null)
            wakeLock = ((PowerManager) c.getSystemService(POWER_SERVICE))
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cink:send");
        return wakeLock;
    }

    @Override
    protected void onHandleIntent(Intent i) {
        try {
            // In case the process dies on the way or the database fails.
            wakeIn(MAX_DELAY_MS);
            boolean offline = false;
            for (Sale s; (s = App.db().nextToSend(System.currentTimeMillis(), MAX_DELAY_MS, offline)) != null; ) {
                // The law requires an immediate first attempt, so new sales are tried even when offline.
                offline = !send(s);
                sendBroadcast(new Intent(CHANGED).setPackage(getPackageName()));
            }
            long next = App.db().nextAttemptTime();
            if (next >= 0) wakeIn(next - System.currentTimeMillis());
            else alarms().cancel(wakeUp());
        } catch (RuntimeException e) {
            // Typically a full disk. Crashing would only repeat it, the alarm set above tries again.
            Log.e("Cink", "Sending stopped", e);
        } finally {
            if (wakeLock(this).isHeld()) wakeLock(this).release();
        }
    }

    /** Returns false if the server could not be reached or asked us to come back later. */
    private boolean send(Sale s) {
        Db db = App.db();
        long now = System.currentTimeMillis();
        Credentials c = App.settings().credentials(s.playground);
        if (c == null || !c.isValidAt(now)) {
            db.setResult(s, Sale.PENDING, null, getString(R.string.no_valid_certificate), s.maybeRegistered, true, now + MAX_DELAY_MS);
            return true;
        }
        if (!s.data.contains("eic_popl=\"" + c.taxpayerId() + "\"")) {
            db.setResult(s, Sale.PENDING, null, getString(R.string.other_taxpayer), s.maybeRegistered, true, now + MAX_DELAY_MS);
            return true;
        }
        Message m;
        try {
            m = Message.sign(c, s.data, now, s.attempts == 0, false);
        } catch (Exception e) {
            Log.e("Cink", "Signing failed", e);
            db.setResult(s, Sale.PENDING, null, getString(R.string.signing_failed, "" + e), s.maybeRegistered, true, now + MAX_DELAY_MS);
            return true;
        }
        if (!db.attemptStarted(s)) return true;
        Response r = Client.send(m, s.playground, false, TIMEOUT_MS);
        Log.i("Cink", s.number + " attempt " + s.attempts + ": " + r.status + " " + r.detail);
        now = System.currentTimeMillis();
        // Once an attempt may have been delivered, a later refusal does not take it back.
        boolean maybe = s.maybeRegistered || r.maybeRegistered;
        switch (r.status) {
            case ACCEPTED:
                db.setResult(s, Sale.REGISTERED, r.pok, r.detail, false, false, 0);
                return true;
            case REJECTED:
                db.setResult(s, Sale.REJECTED, null, r.detail, maybe, false, 0);
                return true;
            case CERTIFICATE:
                db.setResult(s, Sale.PENDING, null, r.detail, maybe, true, now + MAX_DELAY_MS);
                return true;
            default:
                long delay = Math.min(MAX_DELAY_MS, 15_000L << Math.min(s.attempts - 1, 6));
                db.setResult(s, Sale.PENDING, null, r.detail, maybe, false, now + delay);
                return false;
        }
    }

    /** Counts from now and not by the clock, which somebody may set back. */
    private void wakeIn(long delay) {
        alarms().setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + Math.max(5_000, Math.min(delay, MAX_DELAY_MS)), wakeUp());
    }

    private AlarmManager alarms() {
        return (AlarmManager) getSystemService(ALARM_SERVICE);
    }

    private PendingIntent wakeUp() {
        return PendingIntent.getBroadcast(this, 0, new Intent(this, WakeReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
