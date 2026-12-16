package cz.cink.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Base64;
import android.widget.EditText;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Optional PIN that keeps employees out of the settings. Selling, cancelling and refunds do not need it. */
final class Pin {
    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCK_MS = 60_000L;

    private Pin() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("pin", Context.MODE_PRIVATE);
    }

    static boolean isSet(Context c) {
        return prefs(c).contains("hash");
    }

    static void clear(Context c) {
        prefs(c).edit().clear().commit();
    }

    /** Runs the action right away if there is no PIN, otherwise after the right one is entered. */
    static void require(final Activity a, final Runnable action) {
        if (!isSet(a)) {
            action.run();
            return;
        }
        long wait = prefs(a).getLong("locked_until", 0) - SystemClock.elapsedRealtime();
        // A longer wait is left from before a restart.
        if (wait > 0 && wait <= LOCK_MS) {
            MainActivity.alert(a, a.getString(R.string.pin_locked, wait / 1000 + 1));
            return;
        }
        ask(a, R.string.pin_enter, new Answer() {
            @Override
            public void onAnswer(String pin) {
                if (matches(a, pin)) {
                    prefs(a).edit().remove("failures").remove("locked_until").commit();
                    action.run();
                    return;
                }
                int failures = prefs(a).getInt("failures", 0) + 1;
                SharedPreferences.Editor e = prefs(a).edit();
                // Until the right PIN comes, every further failure locks it again.
                if (failures >= MAX_ATTEMPTS) e.putLong("locked_until", SystemClock.elapsedRealtime() + LOCK_MS);
                e.putInt("failures", failures).commit();
                MainActivity.alert(a, a.getString(R.string.pin_wrong));
            }
        });
    }

    /** Asks for a new PIN twice. */
    static void change(final Activity a, final Runnable done) {
        ask(a, R.string.pin_new, new Answer() {
            @Override
            public void onAnswer(final String first) {
                if (!first.matches("[0-9]{4,8}")) {
                    MainActivity.alert(a, a.getString(R.string.pin_invalid));
                    return;
                }
                ask(a, R.string.pin_repeat, new Answer() {
                    @Override
                    public void onAnswer(String second) {
                        if (!first.equals(second)) {
                            MainActivity.alert(a, a.getString(R.string.pin_mismatch));
                            return;
                        }
                        byte[] salt = new byte[16];
                        new SecureRandom().nextBytes(salt);
                        prefs(a).edit().clear().putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                                .putString("hash", Base64.encodeToString(hash(first, salt), Base64.NO_WRAP)).commit();
                        done.run();
                    }
                });
            }
        });
    }

    private static boolean matches(Context c, String pin) {
        byte[] salt = Base64.decode(prefs(c).getString("salt", ""), Base64.NO_WRAP);
        return MessageDigest.isEqual(hash(pin, salt), Base64.decode(prefs(c).getString("hash", ""), Base64.NO_WRAP));
    }

    private static byte[] hash(String pin, byte[] salt) {
        if (pin.isEmpty()) return new byte[0];
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
                    .generateSecret(new PBEKeySpec(pin.toCharArray(), salt, 5000, 160)).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private interface Answer {
        void onAnswer(String pin);
    }

    private static void ask(Activity a, int title, final Answer answer) {
        final EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setTextSize(28);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(MainActivity.padded(e)).setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        answer.onAnswer(e.getText().toString());
                    }
                }).create();
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        d.show();
    }
}
