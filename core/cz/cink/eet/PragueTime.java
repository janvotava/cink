package cz.cink.eet;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

/** Czech local time, regardless of the time zone set on the device. */
public final class PragueTime {
    private static final TimeZone ZONE = TimeZone.getTimeZone("Europe/Prague");

    private PragueTime() {}

    private static Calendar calendar(long ms) {
        Calendar c = new GregorianCalendar(ZONE, Locale.ROOT);
        c.setTimeInMillis(ms);
        return c;
    }

    /** Wire format: 2027-01-08T21:19:40+01:00 */
    public static String wire(long ms) {
        Calendar c = calendar(ms);
        int o = ZONE.getOffset(ms) / 60000;
        return String.format(Locale.ROOT, "%04d-%02d-%02dT%02d:%02d:%02d%s%02d:%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND),
                o < 0 ? "-" : "+", Math.abs(o) / 60, Math.abs(o) % 60);
    }

    /** Midnight starting the day that is {@code days} after the day containing {@code ms}. */
    public static long startOfDay(long ms, int days) {
        Calendar c = calendar(ms);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_MONTH, days);
        return c.getTimeInMillis();
    }

    public static String time(long ms) {
        Calendar c = calendar(ms);
        return String.format(Locale.ROOT, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    public static String date(long ms) {
        Calendar c = calendar(ms);
        return c.get(Calendar.DAY_OF_MONTH) + ". " + (c.get(Calendar.MONTH) + 1) + ". " + c.get(Calendar.YEAR);
    }
}
