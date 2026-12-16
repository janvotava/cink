package cz.cink.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import cz.cink.eet.Amount;
import cz.cink.eet.PragueTime;
import java.util.ArrayList;
import java.util.List;

/** Sales of one day, their details and refunds. */
public final class SalesActivity extends Activity {
    private final BroadcastReceiver changed = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            refresh();
        }
    };
    private final List<Sale> sales = new ArrayList<Sale>();
    private final BaseAdapter adapter = new Adapter();
    private int day;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.sales);
        if (b != null) day = b.getInt("day");
        ListView list = (ListView) findViewById(R.id.list);
        list.setEmptyView(findViewById(R.id.empty));
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> a, View v, int position, long id) {
                showDetail(id);
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("day", day);
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(changed, new IntentFilter(SendService.CHANGED));
        refresh();
    }

    @Override
    protected void onPause() {
        unregisterReceiver(changed);
        super.onPause();
    }

    public void onClose(View v) {
        finish();
    }

    public void onPrevious(View v) {
        day--;
        refresh();
    }

    public void onNext(View v) {
        if (day < 0) day++;
        refresh();
    }

    private void refresh() {
        long now = System.currentTimeMillis(), from = PragueTime.startOfDay(now, day);
        sales.clear();
        sales.addAll(App.db().between(App.settings().isPlayground(), from, PragueTime.startOfDay(now, day + 1)));
        adapter.notifyDataSetChanged();
        long total = 0;
        int count = 0;
        for (Sale s : sales) {
            if (s.status == Sale.CANCELLED) continue;
            total += s.hellers;
            count++;
        }
        ((TextView) findViewById(R.id.date)).setText(day == 0 ? getString(R.string.date_today) : PragueTime.date(from));
        findViewById(R.id.next).setVisibility(day < 0 ? View.VISIBLE : View.INVISIBLE);
        ((TextView) findViewById(R.id.total)).setText(Amount.display(total));
        ((TextView) findViewById(R.id.count)).setText(getString(R.string.count, count));
    }

    private void showDetail(long id) {
        final Sale s = App.db().find(id);
        if (s == null) return;
        boolean unregistered = s.status == Sale.PENDING || s.status == Sale.REJECTED;
        StringBuilder t = new StringBuilder();
        t.append(PragueTime.date(s.time)).append(' ').append(PragueTime.time(s.time));
        t.append('\n').append(getString(R.string.detail_number, s.number)).append("\n\n");
        for (Item i : Item.decode(s.items))
            t.append(i.name).append("  ").append(Amount.display(i.hellers)).append('\n');
        if (!s.items.isEmpty()) t.append('\n');
        if (s.status == Sale.REGISTERED) t.append(getString(R.string.pok, s.pok));
        else t.append(getString(s.status == Sale.PENDING ? R.string.detail_pending
                : s.status == Sale.CANCELLED ? R.string.detail_cancelled : R.string.detail_rejected));
        if (unregistered && s.maybeRegistered) t.append("\n\n").append(getString(R.string.detail_maybe));
        if (s.detail != null && !s.detail.isEmpty())
            t.append("\n\n").append(s.detail.startsWith("UnknownHost") ? getString(R.string.detail_offline) : s.detail);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        content.setPadding(pad, pad / 3, pad, 0);
        TextView text = new TextView(this);
        text.setTextSize(16);
        text.setText(t);
        content.addView(text);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(Amount.display(s.hellers)).setView(scroll)
                .setPositiveButton(R.string.close, null).create();
        if (s.status == Sale.REGISTERED || s.status == Sale.PENDING)
            addAction(dialog, content, R.string.print_receipt, new Runnable() {
                @Override
                public void run() {
                    Receipt.print(SalesActivity.this, App.db().find(s.id));
                }
            });
        if (unregistered)
            addAction(dialog, content, R.string.send_again, new Runnable() {
                @Override
                public void run() {
                    App.db().requeue(s.id);
                    App.db().retryAllNow();
                    SendService.start(SalesActivity.this);
                    refresh();
                }
            });
        boolean canCancel = unregistered && App.db().canCancel(s.id);
        if (canCancel)
            addAction(dialog, content, R.string.cancel_sale, new Runnable() {
                @Override
                public void run() {
                    askCancel(s);
                }
            });
        if (s.status == Sale.REJECTED && !canCancel && !s.acknowledged)
            addAction(dialog, content, R.string.acknowledge, new Runnable() {
                @Override
                public void run() {
                    App.db().acknowledge(s.id);
                }
            });
        if (s.hellers > 0 && App.db().refundable(s.id) > 0)
            addAction(dialog, content, R.string.refund, new Runnable() {
                @Override
                public void run() {
                    askRefund(s);
                }
            });
        dialog.show();
    }

    private void addAction(final AlertDialog dialog, LinearLayout content, int label, final Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                action.run();
            }
        });
        content.addView(b);
    }

    private void askCancel(final Sale s) {
        new AlertDialog.Builder(this).setTitle(getString(R.string.cancel_sale_title, Amount.display(s.hellers)))
                .setMessage(R.string.cancel_sale_message).setNegativeButton(R.string.back, null)
                .setPositiveButton(R.string.cancel_sale, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (!App.db().cancel(s.id))
                            MainActivity.alert(SalesActivity.this, getString(R.string.cancel_sale_failed));
                        refresh();
                    }
                }).show();
    }

    private void askRefund(final Sale s) {
        long left = App.db().refundable(s.id);
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_PHONE);
        e.setText(left / 100 + (left % 100 == 0 ? "" : "," + (left % 100 < 10 ? "0" : "") + left % 100));
        e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle(R.string.refund_title)
                .setMessage(getString(R.string.refund_message, Amount.display(left)))
                .setView(MainActivity.padded(e)).setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.refund_confirm, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        long hellers = Amount.parse(e.getText().toString());
                        if (hellers <= 0 || hellers > App.db().refundable(s.id))
                            MainActivity.alert(SalesActivity.this, getString(R.string.refund_invalid));
                        else if (MainActivity.createSale(SalesActivity.this, -hellers, "", s.id) != null) {
                            day = 0;
                            refresh();
                        }
                    }
                }).show();
    }

    private final class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return sales.size();
        }

        @Override
        public Object getItem(int i) {
            return sales.get(i);
        }

        @Override
        public long getItemId(int i) {
            return sales.get(i).id;
        }

        @Override
        public View getView(int i, View v, ViewGroup parent) {
            if (v == null) v = getLayoutInflater().inflate(R.layout.sale_row, parent, false);
            Sale s = sales.get(i);
            ((TextView) v.findViewById(R.id.time)).setText(PragueTime.time(s.time));
            TextView amount = (TextView) v.findViewById(R.id.amount);
            amount.setText(Amount.display(s.hellers));
            boolean cancelled = s.status == Sale.CANCELLED;
            amount.setPaintFlags(cancelled ? amount.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG
                    : amount.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
            amount.setTextColor(getResources().getColor(cancelled ? R.color.muted : s.hellers < 0 ? R.color.error : R.color.ink));
            TextView status = (TextView) v.findViewById(R.id.status);
            status.setText(s.status == Sale.REGISTERED ? R.string.row_registered
                    : s.status == Sale.PENDING ? R.string.row_pending
                    : cancelled ? R.string.row_cancelled : R.string.row_rejected);
            status.setTextColor(getResources().getColor(s.status == Sale.REGISTERED ? R.color.ok
                    : s.status == Sale.PENDING ? R.color.waiting : cancelled ? R.color.muted : R.color.error));
            return v;
        }
    }
}
