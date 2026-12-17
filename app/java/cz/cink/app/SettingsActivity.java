package cz.cink.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputType;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import cz.cink.eet.Client;
import cz.cink.eet.Credentials;
import cz.cink.eet.Message;
import cz.cink.eet.PragueTime;
import cz.cink.eet.Response;
import java.io.File;
import java.io.InputStream;

/** Certificate, unit number and the switch between the test server and real registration. */
public final class SettingsActivity extends Activity {
    private static final int PICK_CERTIFICATE = 1, PICK_LOGO = 2;
    /** Text fields of the receipt and their names in {@link Settings#receipt}. */
    private static final int[] RECEIPT_VIEWS = {R.id.ico, R.id.company, R.id.street, R.id.city, R.id.dic,
            R.id.receipt_item, R.id.receipt_footer};
    private static final String[] RECEIPT_FIELDS = {"ico", "company", "street", "city", "dic", "item", "footer"};

    private static final String STOPPED_AT = "stoppedAt";

    private long stoppedAt;
    private boolean busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Android may have killed the process in the meantime and only now restores the screen.
        if (b != null && lockIfLeftLong(b.getLong(STOPPED_AT))) return;
        setContentView(R.layout.settings);
        // Android 5.1 has no colour emoji for the heart and draws it in the colour of the text.
        SpannableString about = new SpannableString(getString(R.string.about));
        int heart = about.toString().indexOf('\u2764');
        if (heart >= 0) about.setSpan(new ForegroundColorSpan(0xFFD32F2F), heart, heart + 1, 0);
        ((TextView) findViewById(R.id.about)).setText(about);
        Settings s = App.settings();
        ((EditText) findViewById(R.id.unit)).setText(s.unit(false));
        ((EditText) findViewById(R.id.register_name)).setText(s.register());
        for (int i = 0; i < RECEIPT_VIEWS.length; i++) setText(RECEIPT_VIEWS[i], s.receipt(RECEIPT_FIELDS[i]));
        ((CheckBox) findViewById(R.id.auto_print)).setChecked(s.autoPrint());
        ((CheckBox) findViewById(R.id.sound)).setChecked(s.sound());
        refresh();
    }

    /** Do not stay unlocked for whoever comes next. A short trip to the file picker is fine. */
    @Override
    protected void onStop() {
        super.onStop();
        stoppedAt = SystemClock.elapsedRealtime();
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        lockIfLeftLong(stoppedAt);
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putLong(STOPPED_AT, SystemClock.elapsedRealtime());
    }

    private boolean lockIfLeftLong(long since) {
        long away = SystemClock.elapsedRealtime() - since;
        if (!Pin.isSet(this) || away >= 0 && away <= 2 * 60_000L) return false;
        finish();
        return true;
    }

    public void onPin(View v) {
        if (Pin.isSet(this)) {
            Pin.clear(this);
            refresh();
            return;
        }
        Pin.change(this, new Runnable() {
            @Override
            public void run() {
                refresh();
                MainActivity.alert(SettingsActivity.this, getString(R.string.pin_saved));
            }
        });
    }

    @Override
    protected void onPause() {
        saveFields();
        super.onPause();
    }

    /** Invalid values are not stored. Returns whether everything was valid. */
    private boolean saveFields() {
        Settings s = App.settings();
        for (int i = 0; i < RECEIPT_VIEWS.length; i++) s.setReceipt(RECEIPT_FIELDS[i], text(RECEIPT_VIEWS[i]));
        s.setAutoPrint(((CheckBox) findViewById(R.id.auto_print)).isChecked());
        s.setSound(((CheckBox) findViewById(R.id.sound)).isChecked());
        EditText unit = (EditText) findViewById(R.id.unit), register = (EditText) findViewById(R.id.register_name);
        String u = unit.getText().toString().trim(), r = register.getText().toString().trim();
        boolean unitOk = u.matches(Message.UNIT_PATTERN), registerOk = r.matches(Message.REGISTER_PATTERN);
        // In production an empty unit would block selling, so it can only be cleared in test mode.
        if (unitOk || u.isEmpty() && s.isPlayground()) s.setUnit(u);
        if (registerOk) s.setRegister(r);
        unit.setError(unitOk || u.isEmpty() ? null : getString(R.string.unit_invalid));
        register.setError(registerOk ? null : getString(R.string.register_invalid));
        return (unitOk || u.isEmpty()) && registerOk;
    }

    private String text(int view) {
        return ((EditText) findViewById(view)).getText().toString().trim();
    }

    private void setText(int view, String s) {
        ((EditText) findViewById(view)).setText(s);
    }

    /** Fills in the company from the public register. */
    public void onFindCompany(View v) {
        final String ico = text(R.id.ico).replace(" ", "");
        if (!ico.matches("[0-9]{8}")) {
            ((EditText) findViewById(R.id.ico)).setError(getString(R.string.ico_invalid));
            return;
        }
        final Button button = (Button) findViewById(R.id.find_company);
        button.setEnabled(false);
        new AsyncTask<Void, Void, Ares>() {
            private boolean failed;

            @Override
            protected Ares doInBackground(Void... v) {
                try {
                    return Ares.find(ico);
                } catch (Exception e) {
                    Log.e("Cink", "ARES lookup failed", e);
                    failed = true;
                    return null;
                }
            }

            @Override
            protected void onPostExecute(Ares a) {
                if (isFinishing() || isDestroyed()) return;
                button.setEnabled(true);
                if (a == null) {
                    MainActivity.alert(SettingsActivity.this,
                            getString(failed ? R.string.ares_unavailable : R.string.ares_not_found));
                    return;
                }
                setText(R.id.ico, ico);
                setText(R.id.company, a.company);
                setText(R.id.street, a.street);
                setText(R.id.city, a.city);
                setText(R.id.dic, a.dic);
                saveFields();
            }
        }.execute();
    }

    public void onCheckUpdate(View v) {
        setUpdateButton(R.string.update_checking, false);
        new AsyncTask<Void, Void, Update>() {
            private boolean failed;

            @Override
            protected Update doInBackground(Void... v) {
                try {
                    return Update.find(SettingsActivity.this);
                } catch (Exception e) {
                    Log.e("Cink", "Update check failed", e);
                    failed = true;
                    return null;
                }
            }

            @Override
            protected void onPostExecute(final Update u) {
                if (isFinishing() || isDestroyed()) return;
                setUpdateButton(R.string.update_check, true);
                if (u == null) {
                    MainActivity.alert(SettingsActivity.this,
                            getString(failed ? R.string.update_unavailable : R.string.update_none));
                    return;
                }
                confirm(getString(R.string.update_found, u.version), R.string.update_download, new Runnable() {
                    @Override
                    public void run() {
                        downloadUpdate(u);
                    }
                });
            }
        }.execute();
    }

    private void downloadUpdate(final Update u) {
        // The system installer would refuse the APK.
        if (android.provider.Settings.Secure.getInt(getContentResolver(),
                android.provider.Settings.Secure.INSTALL_NON_MARKET_APPS, 1) == 0) {
            confirm(getString(R.string.update_unknown_sources), R.string.update_open_settings, new Runnable() {
                @Override
                public void run() {
                    open(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS));
                }
            });
            return;
        }
        setUpdateButton(R.string.update_downloading, false);
        new AsyncTask<Void, Void, File>() {
            @Override
            protected File doInBackground(Void... v) {
                try {
                    return u.download(SettingsActivity.this);
                } catch (Exception e) {
                    Log.e("Cink", "Update download failed", e);
                    return null;
                }
            }

            @Override
            protected void onPostExecute(File apk) {
                if (isFinishing() || isDestroyed()) return;
                setUpdateButton(R.string.update_check, true);
                if (apk == null) MainActivity.alert(SettingsActivity.this, getString(R.string.update_failed));
                else open(new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive"));
            }
        }.execute();
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            Log.e("Cink", "Nothing can open " + i, e);
            MainActivity.alert(this, getString(R.string.update_failed));
        }
    }

    private void setUpdateButton(int text, boolean enabled) {
        Button b = (Button) findViewById(R.id.check_update);
        b.setText(text);
        b.setEnabled(enabled);
    }

    public void onPickLogo(View v) {
        if (Receipt.logoFile(this).delete()) refresh();
        else pickFile("image/*", PICK_LOGO);
    }

    public void onPrintSample(View v) {
        saveFields();
        Receipt.print(this, Receipt.sample());
    }

    private void refresh() {
        ((Button) findViewById(R.id.pin)).setText(Pin.isSet(this) ? R.string.pin_remove : R.string.pin_set);
        ((Button) findViewById(R.id.pick_logo))
                .setText(Receipt.logoFile(this).exists() ? R.string.remove_logo : R.string.pick_logo);
        boolean playground = App.settings().isPlayground();
        enableRegistrationFields();
        ((TextView) findViewById(R.id.mode)).setText(playground ? R.string.mode_test : R.string.mode_production);
        ((Button) findViewById(R.id.mode_switch))
                .setText(playground ? R.string.switch_to_production : R.string.switch_to_test);
        Credentials c = App.settings().credentials(false);
        ((TextView) findViewById(R.id.certificate)).setText(c == null ? getString(R.string.certificate_none)
                : getString(R.string.certificate_info, c.taxpayerId(), PragueTime.date(c.expiresAt())));
    }

    public void onClose(View v) {
        finish();
    }

    public void onTestConnection(View v) {
        if (saveFields()) verify(App.settings().isPlayground(), null, null);
    }

    public void onSwitchMode(View v) {
        if (!App.settings().isPlayground()) {
            confirm(getString(R.string.confirm_test), R.string.turn_on, new Runnable() {
                @Override
                public void run() {
                    App.settings().setProduction(false);
                    refresh();
                }
            });
            return;
        }
        if (!saveFields()) return;
        Credentials c = App.settings().credentials(false);
        if (c == null || App.settings().unit(false).isEmpty()) {
            MainActivity.alert(this, getString(R.string.production_requirements));
            return;
        }
        // Only after the production server accepts our signature and data in verify-only mode.
        verify(false, null, new Runnable() {
            @Override
            public void run() {
                confirm(getString(R.string.confirm_production), R.string.turn_on, new Runnable() {
                    @Override
                    public void run() {
                        App.settings().setProduction(true);
                        refresh();
                    }
                });
            }
        });
    }

    private void confirm(String text, int button, final Runnable action) {
        new AlertDialog.Builder(this).setMessage(text).setNegativeButton(R.string.cancel, null)
                .setPositiveButton(button, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        action.run();
                    }
                }).show();
    }

    /**
     * Sends a verify-only message, which the tax office checks but does not register. With a new certificate
     * that is not stored yet the user may go on even after a failure, the server can be just out of order.
     */
    private void verify(final boolean playground, final Credentials unstored, final Runnable onSuccess) {
        setBusy(true);
        new AsyncTask<Void, Void, String>() {
            @Override
            protected String doInBackground(Void... v) {
                try {
                    Settings s = App.settings();
                    Credentials c = unstored != null ? unstored : s.credentials(playground);
                    long now = System.currentTimeMillis();
                    if (c == null || !c.isValidAt(now)) return getString(R.string.no_valid_certificate);
                    String data = Message.data(c.taxpayerId(), s.unit(playground), s.register(), "0", now, 100);
                    Response r = Client.send(Message.sign(c, data, now, true, true), playground, true, 15_000);
                    return r.status == Response.Status.VERIFIED ? null : getString(R.string.connection_failed, r.detail);
                } catch (Exception e) {
                    return getString(R.string.connection_failed, e.toString());
                }
            }

            @Override
            protected void onPostExecute(String problem) {
                if (isFinishing() || isDestroyed()) return;
                setBusy(false);
                if (problem != null && unstored != null)
                    confirm(problem + "\n\n" + getString(R.string.replace_anyway), R.string.replace, onSuccess);
                else if (problem != null) MainActivity.alert(SettingsActivity.this, problem);
                else if (onSuccess != null) onSuccess.run();
                else MainActivity.alert(SettingsActivity.this, getString(R.string.connection_ok));
            }
        }.execute();
    }

    private void setBusy(boolean busy) {
        this.busy = busy;
        findViewById(R.id.progress).setVisibility(busy ? View.VISIBLE : View.INVISIBLE);
        findViewById(R.id.test_connection).setEnabled(!busy);
        findViewById(R.id.mode_switch).setEnabled(!busy);
        findViewById(R.id.pick_certificate).setEnabled(!busy);
        enableRegistrationFields();
    }

    /** They go into every sale for good, so they are verified on the way to production and fixed there. */
    private void enableRegistrationFields() {
        boolean enabled = !busy && App.settings().isPlayground();
        findViewById(R.id.unit).setEnabled(enabled);
        findViewById(R.id.register_name).setEnabled(enabled);
    }

    public void onPickCertificate(View v) {
        pickFile("*/*", PICK_CERTIFICATE);
    }

    private void pickFile(String type, int request) {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(type), request);
        } catch (ActivityNotFoundException e) {
            MainActivity.alert(this, getString(R.string.no_file_picker));
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent i) {
        if (request == PICK_LOGO && result == RESULT_OK && i != null && i.getData() != null) {
            try {
                Receipt.importLogo(this, i.getData());
            } catch (Exception e) {
                Log.e("Cink", "Logo import failed", e);
                MainActivity.alert(this, getString(R.string.logo_unreadable));
            }
            refresh();
            return;
        }
        if (request != PICK_CERTIFICATE || result != RESULT_OK || i == null || i.getData() == null) return;
        final Uri file = i.getData();
        final EditText password = new EditText(this);
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        new AlertDialog.Builder(this).setTitle(R.string.certificate_password)
                .setMessage(R.string.certificate_password_hint).setView(MainActivity.padded(password))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        importCertificate(file, password.getText().toString().trim().toCharArray());
                    }
                }).show();
    }

    private void importCertificate(Uri file, char[] password) {
        try {
            final Credentials c;
            InputStream in = getContentResolver().openInputStream(file);
            try {
                c = Credentials.fromP12(in, password);
            } finally {
                in.close();
            }
            if (c.isPlayground()) {
                MainActivity.alert(this, getString(R.string.certificate_is_test));
            } else if (c.taxpayerId() == null || !c.isValidAt(System.currentTimeMillis())) {
                MainActivity.alert(this, getString(R.string.certificate_invalid));
            } else {
                long others = App.db().pendingOfOthers(c.taxpayerId());
                if (others == 0) verifyAndStore(c);
                else confirm(getString(R.string.waiting_of_others, others), R.string.replace, new Runnable() {
                    @Override
                    public void run() {
                        verifyAndStore(c);
                    }
                });
            }
        } catch (Exception e) {
            Log.e("Cink", "Certificate import failed", e);
            MainActivity.alert(this, getString(R.string.certificate_unreadable));
        }
    }

    /** In production the tax office has to accept the new certificate before it replaces the working one. */
    private void verifyAndStore(final Credentials c) {
        Runnable store = new Runnable() {
            @Override
            public void run() {
                try {
                    App.settings().storeProduction(c);
                } catch (Exception e) {
                    Log.e("Cink", "Cannot store the certificate", e);
                    MainActivity.alert(SettingsActivity.this, getString(R.string.certificate_not_stored));
                    return;
                }
                App.db().retryAllNow();
                SendService.start(SettingsActivity.this);
                refresh();
                MainActivity.alert(SettingsActivity.this, getString(R.string.certificate_imported));
            }
        };
        if (App.settings().isPlayground()) store.run();
        else verify(false, c, store);
    }
}
