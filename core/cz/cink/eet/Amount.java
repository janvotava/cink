package cz.cink.eet;

/** Money in hellers (1 CZK = 100). */
public final class Amount {
    private Amount() {}

    /** Wire format: exactly two decimals, e.g. -187.20. */
    public static String wire(long hellers) {
        long a = Math.abs(hellers);
        if (a >= 10_000_000_000L) throw new IllegalArgumentException("Amount out of EET range");
        return (hellers < 0 ? "-" : "") + a / 100 + "." + (a % 100 < 10 ? "0" : "") + a % 100;
    }

    /** Czech display format: 1 250 Kč, −89,50 Kč. */
    public static String display(long hellers) {
        long a = Math.abs(hellers);
        StringBuilder s = new StringBuilder(Long.toString(a / 100));
        for (int i = s.length() - 3; i > 0; i -= 3) s.insert(i, ' ');
        if (a % 100 != 0) s.append(',').append(a % 100 < 10 ? "0" : "").append(a % 100);
        return (hellers < 0 ? "−" : "") + s + " Kč";
    }

    /** "1250", "89,5", "89.50" to hellers; -1 if invalid. */
    public static long parse(String t) {
        if (t == null || !t.matches("[0-9]{1,7}([,.][0-9]{0,2})?")) return -1;
        String[] p = t.split("[,.]", -1);
        long h = Long.parseLong(p[0]) * 100;
        if (p.length == 2 && !p[1].isEmpty()) h += Long.parseLong(p[1]) * (p[1].length() == 1 ? 10 : 1);
        return h;
    }
}
