package cz.cink.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import cz.cink.eet.Amount;
import cz.cink.eet.Credentials;
import cz.cink.eet.PragueTime;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/** The till: type an amount, register it. */
public final class MainActivity extends Activity {
    private static final long HOUR = 3600_000L;
    /** Release day. An earlier device clock is certainly wrong. */
    private static final long EARLIEST_CLOCK = 1797202800000L;

    private final Handler handler = new Handler();
    private final Runnable hideResult = new Runnable() {
        @Override
        public void run() {
            hideResult();
        }
    };
    private final Runnable stopWaiting = new Runnable() {
        @Override
        public void run() {
            gaveUpWaiting = true;
            showResult();
        }
    };
    private final BroadcastReceiver changed = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            refresh();
            if (shownId != 0) showResult();
        }
    };

    private String typed = "";
    /** Description of the typed amount, or empty for the usual one. */
    private String itemName = "";
    /** Items entered before the typed amount. Usually none. */
    private List<Item> items = new ArrayList<Item>();
    /** Sale in the result panel, or 0 when the panel is hidden. */
    private long shownId;
    private int shownStatus;
    /** The panel says the sale is saved, although it may still be on its way. */
    private boolean gaveUpWaiting;
    private boolean printed;
    private AlertDialog damageWarning;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.main);
        if (b != null) {
            typed = b.getString("typed", "");
            itemName = b.getString("itemName", "");
            items = Item.decode(b.getString("items"));
        }
        findViewById(R.id.backspace).setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                setTyped("");
                return true;
            }
        });
        setTyped(typed);
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("typed", typed);
        b.putString("itemName", itemName);
        b.putString("items", Item.encode(items));
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(changed, new IntentFilter(SendService.CHANGED));
        refresh();
        if (shownId != 0) showResult();
    }

    @Override
    protected void onPause() {
        unregisterReceiver(changed);
        super.onPause();
    }

    /** Digit and comma keys, see android:onClick in the layout. */
    public void onKey(View v) {
        String next = typed + ((Button) v).getText();
        if (next.equals(",")) next = "0,";
        if (next.matches("0[0-9]")) next = next.substring(1);
        if (Amount.parse(next) >= 0) setTyped(next);
    }

    public void onBackspace(View v) {
        if (!typed.isEmpty()) setTyped(typed.substring(0, typed.length() - 1));
    }

    private void setTyped(String s) {
        typed = s;
        int comma = s.indexOf(',');
        StringBuilder shown = new StringBuilder(s.isEmpty() ? "0" : s);
        for (int i = (comma < 0 ? shown.length() : comma) - 3; i > 0; i -= 3) shown.insert(i, ' ');
        TextView amount = (TextView) findViewById(R.id.amount);
        amount.setText(shown + " Kč");
        amount.setTextSize(shown.length() > 9 ? 40 : 56);
        showItems();
    }

    /** With a description or other items the typed amount is added first, and registered once nothing is typed. */
    private boolean isAddingItem() {
        return Amount.parse(typed) > 0 && (!itemName.isEmpty() || !items.isEmpty());
    }

    private void showItems() {
        ((TextView) findViewById(R.id.item_name)).setText(itemName.isEmpty() ? App.settings().defaultItem() : itemName);
        Button register = (Button) findViewById(R.id.register);
        register.setEnabled(Amount.parse(typed) > 0 || !items.isEmpty());
        register.setText(isAddingItem() ? getString(R.string.add_item) : items.isEmpty() ? getString(R.string.register)
                : getString(R.string.register_total, Amount.display(Item.total(items))));
        StringBuilder lines = new StringBuilder();
        for (Item i : items)
            lines.append(lines.length() > 0 ? " + " : "").append(i.name).append(' ').append(Amount.display(i.hellers));
        TextView list = (TextView) findViewById(R.id.items);
        list.setText(lines);
        list.setVisibility(items.isEmpty() ? View.INVISIBLE : View.VISIBLE);
    }

    /** Changes the description of the typed amount. */
    public void onItemName(View v) {
        final EditText name = new EditText(this);
        name.setHint(App.settings().defaultItem());
        name.setText(itemName);
        name.setSelection(itemName.length());
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.item_title).setView(padded(name))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        itemName = new Item(name.getText().toString(), 0).name;
                        showItems();
                    }
                }).create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
    }

    /** Tapping the list of items offers to remove them. */
    public void onItems(View v) {
        String[] lines = new String[items.size()];
        for (int i = 0; i < lines.length; i++)
            lines[i] = items.get(i).name + "  " + Amount.display(items.get(i).hellers);
        new AlertDialog.Builder(this).setTitle(R.string.item_remove)
                .setItems(lines, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        items.remove(which);
                        showItems();
                    }
                }).setNegativeButton(R.string.back, null).show();
    }

    public void onRegister(View v) {
        if (shownId != 0) return;
        if (isAddingItem()) {
            items.add(new Item(itemName.isEmpty() ? App.settings().defaultItem() : itemName, Amount.parse(typed)));
            itemName = "";
            setTyped("");
            return;
        }
        long hellers = items.isEmpty() ? Amount.parse(typed) : Item.total(items);
        if (hellers <= 0) return;
        Sale s = createSale(this, hellers, Item.encode(items), 0);
        if (s == null) return;
        items.clear();
        itemName = "";
        setTyped("");
        shownId = s.id;
        shownStatus = -1;
        printed = false;
        gaveUpWaiting = false;
        showResult();
        // Do not keep the customer waiting: after a while say it is saved, sending goes on.
        handler.postDelayed(stopWaiting, 6_000);
    }

    /** Stores a sale or refund and starts sending it. Shows a message and returns null if it cannot. */
    static Sale createSale(Activity a, long hellers, String items, long refundOf) {
        Settings settings = App.settings();
        boolean playground = settings.isPlayground();
        long now = System.currentTimeMillis();
        if (now < EARLIEST_CLOCK) {
            askToFixClock(a, a.getString(R.string.wrong_clock, PragueTime.date(now), PragueTime.time(now)));
            return null;
        }
        // With another zone a clock set by hand looks right but is hours off. Network time is right in any zone.
        boolean setByHand = android.provider.Settings.Global.getInt(a.getContentResolver(),
                android.provider.Settings.Global.AUTO_TIME, 0) == 0;
        if (setByHand && TimeZone.getDefault().getOffset(now) != TimeZone.getTimeZone("Europe/Prague").getOffset(now)) {
            askToFixClock(a, a.getString(R.string.wrong_time_zone));
            return null;
        }
        Credentials c = settings.credentials(playground);
        if (c == null || c.taxpayerId() == null) {
            alert(a, a.getString(R.string.no_valid_certificate));
            return null;
        }
        try {
            Sale s = App.db().create(playground, c.taxpayerId(), settings.unit(playground), settings.register(),
                    hellers, items, refundOf);
            SendService.start(a);
            return s;
        } catch (RuntimeException e) {
            alert(a, a.getString(R.string.not_saved, e.getMessage()));
            return null;
        }
    }

    private static void askToFixClock(final Activity a, String text) {
        new AlertDialog.Builder(a).setMessage(text).setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.open_clock_settings, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        a.startActivity(new Intent(android.provider.Settings.ACTION_DATE_SETTINGS));
                    }
                }).show();
    }

    /** Lines up a text field in a dialog with the dialog's title. */
    static View padded(View field) {
        FrameLayout f = new FrameLayout(field.getContext());
        int side = (int) (20 * field.getResources().getDisplayMetrics().density);
        f.setPadding(side, side / 3, side, 0);
        f.addView(field);
        return f;
    }

    static void alert(Activity a, String text) {
        new AlertDialog.Builder(a).setMessage(text).setPositiveButton(R.string.ok, null).show();
    }

    private void showResult() {
        Sale s = shownId == 0 ? null : App.db().find(shownId);
        if (s == null) return;
        boolean sending = s.status == Sale.PENDING && s.detail == null && !gaveUpWaiting;
        int title = R.string.result_sending, color = R.color.sending;
        String detail = "";
        if (s.status == Sale.REGISTERED) {
            title = R.string.result_registered;
            color = R.color.ok;
            detail = getString(R.string.pok, s.pok);
        } else if (s.status == Sale.REJECTED) {
            title = R.string.result_rejected;
            color = R.color.error;
            detail = s.detail;
        } else if (!sending) {
            title = R.string.result_saved;
            color = R.color.waiting;
            detail = getString(s.blocked ? R.string.result_blocked_detail : R.string.result_saved_detail);
        }
        View panel = findViewById(R.id.result);
        panel.setVisibility(View.VISIBLE);
        panel.setBackgroundColor(getResources().getColor(color));
        ((TextView) findViewById(R.id.result_title)).setText(title);
        ((TextView) findViewById(R.id.result_amount)).setText(Amount.display(s.hellers));
        ((TextView) findViewById(R.id.result_detail)).setText(detail);
        findViewById(R.id.result_progress).setVisibility(sending ? View.VISIBLE : View.GONE);
        findViewById(R.id.result_next).setVisibility(sending ? View.INVISIBLE : View.VISIBLE);
        if (s.status == Sale.REGISTERED && shownStatus != Sale.REGISTERED) {
            handler.removeCallbacks(stopWaiting);
            handler.postDelayed(hideResult, 6_000);
            if (App.settings().sound()) ding();
        }
        shownStatus = s.status;
        boolean printable = !sending && s.status != Sale.REJECTED;
        findViewById(R.id.result_print).setVisibility(printable ? View.VISIBLE : View.INVISIBLE);
        if (printable && !printed && App.settings().autoPrint()) print(s);
    }

    private void ding() {
        MediaPlayer p = MediaPlayer.create(this, R.raw.ding);
        if (p == null) return;
        p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer m) {
                m.release();
            }
        });
        p.start();
    }

    public void onPrint(View v) {
        Sale s = App.db().find(shownId);
        if (s != null) print(s);
    }

    private void print(Sale s) {
        printed = true;
        Receipt.print(this, s);
    }

    public void onResultClose(View v) {
        hideResult();
    }

    private void hideResult() {
        handler.removeCallbacks(hideResult);
        handler.removeCallbacks(stopWaiting);
        shownId = 0;
        findViewById(R.id.result).setVisibility(View.GONE);
        refresh();
    }

    @Override
    public void onBackPressed() {
        if (shownId == 0) super.onBackPressed();
        else if (findViewById(R.id.result_next).getVisibility() == View.VISIBLE) hideResult();
    }

    public void onSales(View v) {
        startActivity(new Intent(this, SalesActivity.class));
    }

    public void onSettings(View v) {
        Pin.require(this, new Runnable() {
            @Override
            public void run() {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        });
    }

    private void refresh() {
        boolean playground = App.settings().isPlayground();
        showItems();
        findViewById(R.id.test_badge).setVisibility(playground ? View.VISIBLE : View.GONE);
        long now = System.currentTimeMillis();
        long total = App.db().total(playground, PragueTime.startOfDay(now, 0), PragueTime.startOfDay(now, 1));
        ((TextView) findViewById(R.id.today)).setText(getString(R.string.today, Amount.display(total)));
        String notice = notice(playground, now);
        TextView n = (TextView) findViewById(R.id.notice);
        n.setText(notice);
        n.setVisibility(notice == null ? View.GONE : View.VISIBLE);
        warnAboutDamage();
    }

    /** Returns at every start until somebody confirms it. */
    private void warnAboutDamage() {
        long time = App.settings().databaseDamaged();
        if (time == 0 || damageWarning != null && damageWarning.isShowing()) return;
        damageWarning = new AlertDialog.Builder(this).setCancelable(false)
                .setMessage(getString(R.string.database_damaged, PragueTime.date(time), PragueTime.time(time)))
                .setPositiveButton(R.string.understood, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        App.settings().setDatabaseDamaged(0);
                    }
                }).show();
    }

    /** The most urgent problem, or null. */
    private String notice(boolean playground, long now) {
        Db db = App.db();
        if (playground) {
            long left = db.rejected(false) + db.pending(false);
            if (left > 0) return getString(R.string.notice_production, left);
        }
        long rejected = db.rejected(playground), pending = db.pending(playground);
        if (rejected > 0) return getString(R.string.notice_rejected, rejected);
        Credentials c = App.settings().credentials(playground);
        if (c == null || !c.isValidAt(now)) return getString(R.string.no_valid_certificate);
        long blocked = db.blocked(playground);
        if (blocked > 0) return getString(R.string.notice_blocked, blocked);
        long oldest = db.oldestPending(playground);
        if (pending > 0 && now - oldest > 24 * HOUR)
            return getString(R.string.notice_late, pending, (now - oldest) / HOUR);
        if (c.expiresAt() - now < 30 * 24 * HOUR)
            return getString(R.string.notice_expiring, PragueTime.date(c.expiresAt()));
        // The sale being sent right now is in the result panel already.
        return pending > 0 && shownId == 0 ? getString(R.string.notice_pending, pending) : null;
    }
}
