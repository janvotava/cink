package cz.cink.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.DatabaseErrorHandler;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;
import cz.cink.eet.Message;
import java.io.File;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Sales. A sale is always stored here first and sent afterwards. */
final class Db extends SQLiteOpenHelper {
    private static final String COLUMNS =
            "id,playground,number,time,hellers,data,status,pok,detail,attempts,refund_of,maybe_registered,items,blocked,acknowledged";

    /** Set when a damaged database has been put aside and not yet reopened as a new one. */
    private static volatile boolean replaced;
    /** The last connection whose file was put aside. */
    private static SQLiteDatabase damaged;

    Db(Context c) {
        super(c, "cink.db", null, 4, new DatabaseErrorHandler() {
            /** Android would delete a damaged database. Put it aside for a rescue and start a new one. */
            @Override
            public void onCorruption(SQLiteDatabase d) {
                putAside(d);
            }
        });
    }

    private static synchronized void putAside(SQLiteDatabase d) {
        // Another thread has been here with the same connection, the file on the disk is already the new one.
        if (d == damaged && !d.isOpen()) return;
        damaged = d;
        String path = d.getPath();
        long now = System.currentTimeMillis();
        try {
            d.close();
        } catch (RuntimeException e) {
            Log.e("Cink", "Cannot close the damaged database", e);
        }
        App.settings().setDatabaseDamaged(now);
        for (String suffix : new String[] {"", "-journal", "-wal", "-shm"})
            new File(path + suffix).renameTo(new File(path + ".damaged-" + now + suffix));
        replaced = true;
    }

    @Override
    public SQLiteDatabase getReadableDatabase() {
        return getWritableDatabase();
    }

    /** Opening a damaged database fails once even though the handler has just made room for a new one. */
    @Override
    public synchronized SQLiteDatabase getWritableDatabase() {
        try {
            SQLiteDatabase d = super.getWritableDatabase();
            replaced = false;
            return d;
        } catch (RuntimeException e) {
            if (!replaced) throw e;
            replaced = false;
            return super.getWritableDatabase();
        }
    }

    @Override
    public void onConfigure(SQLiteDatabase d) {
        d.execSQL("PRAGMA synchronous=FULL");
    }

    @Override
    public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE sale(id INTEGER PRIMARY KEY AUTOINCREMENT, playground INTEGER NOT NULL,"
                + " number TEXT NOT NULL, time INTEGER NOT NULL, hellers INTEGER NOT NULL, data TEXT NOT NULL,"
                + " status INTEGER NOT NULL DEFAULT 0, pok TEXT, detail TEXT, attempts INTEGER NOT NULL DEFAULT 0,"
                + " next_attempt INTEGER NOT NULL DEFAULT 0, refund_of INTEGER NOT NULL DEFAULT 0,"
                + " maybe_registered INTEGER NOT NULL DEFAULT 0, items TEXT NOT NULL DEFAULT '',"
                + " blocked INTEGER NOT NULL DEFAULT 0, acknowledged INTEGER NOT NULL DEFAULT 0,"
                + " UNIQUE(playground, number))");
        d.execSQL("CREATE INDEX sale_time ON sale(playground, time)");
        d.execSQL("CREATE INDEX sale_status ON sale(status)");
        d.execSQL("CREATE INDEX sale_refund ON sale(refund_of)");
        // A random prefix keeps numbers unique after a reinstall or on a second device.
        d.execSQL("CREATE TABLE series(playground INTEGER PRIMARY KEY, prefix TEXT NOT NULL, last INTEGER NOT NULL)");
        d.execSQL("INSERT INTO series VALUES(0,?,0)", new Object[] {randomPrefix()});
        d.execSQL("INSERT INTO series VALUES(1,?,0)", new Object[] {"T" + randomPrefix()});
    }

    @Override
    public void onUpgrade(SQLiteDatabase d, int from, int to) {
        // No terminal has anything older than version 3.
        d.execSQL("ALTER TABLE sale ADD COLUMN blocked INTEGER NOT NULL DEFAULT 0");
        d.execSQL("ALTER TABLE sale ADD COLUMN acknowledged INTEGER NOT NULL DEFAULT 0");
        d.execSQL("CREATE INDEX sale_refund ON sale(refund_of)");
    }

    private static String randomPrefix() {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 5; i++) s.append(alphabet.charAt(r.nextInt(alphabet.length())));
        return s.toString();
    }

    /**
     * Takes the next number and stores the sale in one transaction. For refunds the same
     * transaction checks that no more is returned than what is left of the original sale.
     */
    Sale create(boolean playground, String taxpayerId, String unit, String register, long hellers, String items,
            long refundOf) {
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            if (refundOf != 0 && (hellers >= 0 || refundable(refundOf) + hellers < 0))
                throw new IllegalArgumentException("Refund exceeds the original sale");
            int env = playground ? 1 : 0;
            d.execSQL("UPDATE series SET last=last+1 WHERE playground=" + env);
            Sale s = new Sale();
            Cursor c = d.rawQuery("SELECT prefix,last FROM series WHERE playground=" + env, null);
            try {
                c.moveToFirst();
                s.number = String.format(Locale.ROOT, "%s-%06d", c.getString(0), c.getLong(1));
            } finally {
                c.close();
            }
            s.playground = playground;
            s.time = System.currentTimeMillis();
            s.hellers = hellers;
            s.items = items;
            s.refundOf = refundOf;
            s.data = Message.data(taxpayerId, unit, register, s.number, s.time, hellers);
            ContentValues v = new ContentValues();
            v.put("playground", env);
            v.put("number", s.number);
            v.put("time", s.time);
            v.put("hellers", hellers);
            v.put("data", s.data);
            v.put("items", items);
            v.put("refund_of", refundOf);
            s.id = d.insertOrThrow("sale", null, v);
            d.setTransactionSuccessful();
            return s;
        } finally {
            d.endTransaction();
        }
    }

    /**
     * Stored BEFORE sending, so that after a crash we know the message may have been delivered.
     * Returns false if the user has cancelled the sale in the meantime.
     */
    boolean attemptStarted(Sale s) {
        if (update("UPDATE sale SET attempts=attempts+1, maybe_registered=1 WHERE status=0 AND id=" + s.id) == 0)
            return false;
        s.attempts++;
        return true;
    }

    /**
     * Cancels a sale that certainly is not registered. Refused while it is being sent, when an earlier
     * attempt may have been delivered, and when it has refunds. One statement, so it cannot race the sender.
     */
    boolean cancel(long id) {
        return update("UPDATE sale SET status=3 WHERE " + cancellable(id)) == 1;
    }

    boolean canCancel(long id) {
        return number("SELECT COUNT(*) FROM sale WHERE " + cancellable(id), 0) == 1;
    }

    private static String cancellable(long id) {
        return "id=" + id + " AND status IN (0,2) AND maybe_registered=0"
                + " AND NOT EXISTS (SELECT 1 FROM sale r WHERE r.refund_of=" + id + " AND r.status<>3)";
    }

    private int update(String sql) {
        SQLiteStatement s = getWritableDatabase().compileStatement(sql);
        try {
            return s.executeUpdateDelete();
        } finally {
            s.close();
        }
    }

    /** Registered and cancelled sales are final and are never overwritten. */
    void setResult(Sale s, int status, String pok, String detail, boolean maybeRegistered, boolean blocked,
            long nextAttempt) {
        ContentValues v = new ContentValues();
        v.put("status", status);
        v.put("pok", pok);
        v.put("detail", detail);
        v.put("maybe_registered", maybeRegistered ? 1 : 0);
        v.put("blocked", blocked ? 1 : 0);
        v.put("next_attempt", nextAttempt);
        getWritableDatabase().update("sale", v, "id=" + s.id + " AND status IN (0,2)", null);
    }

    void retryAllNow() {
        getWritableDatabase().execSQL("UPDATE sale SET next_attempt=0 WHERE status=" + Sale.PENDING);
    }

    /** Puts a rejected sale back into the queue with the same data. */
    void requeue(long id) {
        getWritableDatabase().execSQL("UPDATE sale SET status=0,next_attempt=0,acknowledged=0 WHERE status=2 AND id=" + id);
    }

    /** Stops reminding of a rejected sale that cannot be cancelled. */
    void acknowledge(long id) {
        getWritableDatabase().execSQL("UPDATE sale SET acknowledged=1 WHERE status=2 AND id=" + id);
    }

    /**
     * New sales go first, so that a backlog never delays the customer at the counter. A time further away
     * than the longest delay was planned before somebody set the clock back, so it does not count.
     */
    Sale nextToSend(long now, long maxDelay, boolean onlyNew) {
        List<Sale> l = query("status=0 AND (next_attempt<=" + now + " OR next_attempt>" + (now + maxDelay) + ")"
                + (onlyNew ? " AND attempts=0" : "")
                + " ORDER BY attempts>0, id LIMIT 1");
        return l.isEmpty() ? null : l.get(0);
    }

    /** Earliest planned attempt, or -1 if nothing is waiting. */
    long nextAttemptTime() {
        return number("SELECT MIN(next_attempt) FROM sale WHERE status=0", -1);
    }

    List<Sale> between(boolean playground, long from, long to) {
        return query("playground=" + (playground ? 1 : 0) + " AND time>=" + from + " AND time<" + to
                + " ORDER BY id DESC");
    }

    Sale find(long id) {
        List<Sale> l = query("id=" + id);
        return l.isEmpty() ? null : l.get(0);
    }

    long total(boolean playground, long from, long to) {
        return number("SELECT SUM(hellers) FROM sale WHERE status<>3 AND playground=" + (playground ? 1 : 0)
                + " AND time>=" + from + " AND time<" + to, 0);
    }

    long pending(boolean playground) {
        return count(playground, "status=0");
    }

    /** Waiting production sales that a certificate of this taxpayer cannot sign. */
    long pendingOfOthers(String taxpayerId) {
        return count(false, "status=0 AND data NOT LIKE '%eic_popl=\"" + taxpayerId + "\"%'");
    }

    /** Waiting sales that will not be sent until the user does something about the certificate. */
    long blocked(boolean playground) {
        return count(playground, "status=0 AND blocked=1");
    }

    long rejected(boolean playground) {
        return count(playground, "status=2 AND acknowledged=0");
    }

    private long count(boolean playground, String where) {
        return number("SELECT COUNT(*) FROM sale WHERE playground=" + (playground ? 1 : 0) + " AND " + where, 0);
    }

    /** Time of the oldest waiting sale, or 0. */
    long oldestPending(boolean playground) {
        return number("SELECT MIN(time) FROM sale WHERE playground=" + (playground ? 1 : 0) + " AND status=0", 0);
    }

    /** What is left of a sale after its refunds. Nothing if it was certainly not registered. */
    long refundable(long id) {
        return number("SELECT SUM(hellers) FROM sale WHERE status<>3 AND (id=" + id + " OR refund_of=" + id + ")"
                + " AND EXISTS (SELECT 1 FROM sale o WHERE o.id=" + id
                + " AND (o.status IN (0,1) OR o.status=2 AND o.maybe_registered=1))", 0);
    }

    private long number(String sql, long ifNull) {
        Cursor c = getReadableDatabase().rawQuery(sql, null);
        try {
            return c.moveToFirst() && !c.isNull(0) ? c.getLong(0) : ifNull;
        } finally {
            c.close();
        }
    }

    private List<Sale> query(String where) {
        Cursor c = getReadableDatabase().rawQuery("SELECT " + COLUMNS + " FROM sale WHERE " + where, null);
        try {
            List<Sale> l = new ArrayList<Sale>();
            while (c.moveToNext()) {
                Sale s = new Sale();
                s.id = c.getLong(0);
                s.playground = c.getInt(1) == 1;
                s.number = c.getString(2);
                s.time = c.getLong(3);
                s.hellers = c.getLong(4);
                s.data = c.getString(5);
                s.status = c.getInt(6);
                s.pok = c.getString(7);
                s.detail = c.getString(8);
                s.attempts = c.getInt(9);
                s.refundOf = c.getLong(10);
                s.maybeRegistered = c.getInt(11) == 1;
                s.items = c.getString(12);
                s.blocked = c.getInt(13) == 1;
                s.acknowledged = c.getInt(14) == 1;
                l.add(s);
            }
            return l;
        } finally {
            c.close();
        }
    }
}
