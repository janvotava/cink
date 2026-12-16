package cz.cink.app;

import java.util.ArrayList;
import java.util.List;

/** One line of a receipt. Only for the customer, EET gets just the total. */
final class Item {
    final String name;
    final long hellers;

    Item(String name, long hellers) {
        this.name = name.replaceAll("\\s+", " ").trim();
        this.hellers = hellers;
    }

    /** One item per line: amount, tab, name. */
    static String encode(List<Item> items) {
        StringBuilder s = new StringBuilder();
        for (Item i : items) s.append(i.hellers).append('\t').append(i.name).append('\n');
        return s.toString();
    }

    static List<Item> decode(String s) {
        List<Item> items = new ArrayList<Item>();
        if (s != null)
            for (String line : s.split("\n")) {
                int tab = line.indexOf('\t');
                if (tab > 0) items.add(new Item(line.substring(tab + 1), Long.parseLong(line.substring(0, tab))));
            }
        return items;
    }

    static long total(List<Item> items) {
        long total = 0;
        for (Item i : items) total += i.hellers;
        return total;
    }
}
