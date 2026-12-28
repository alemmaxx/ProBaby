package com.probaby.app;

import java.util.ArrayList;
import java.util.List;

/* How long the baby phone's battery will last. Nothing is assumed about the battery: the real fall is measured,
   so a worn battery, a hot room or recording all shorten the answer by themselves. */
public final class Fuel {
    private static final long HOUR = 3_600_000L; private static final int NEED = 3, KEEP = 10, EMPTY = 3;
    private final List<long[]> fall = new ArrayList<>();   // {time, percent}, one for every percent
    private long seen; private double rate;                // last time heard, last measured percent an hour
    public Fuel(String saved) {
        try { String[] a = saved.split(";"); rate = Double.parseDouble(a[0]); seen = Long.parseLong(a[1]); for (int i = 2; i < a.length; i++) { String[] b = a[i].split(":"); fall.add(new long[]{Long.parseLong(b[0]), Long.parseLong(b[1])}); } }
        catch (RuntimeException e) { rate = 0; seen = 0; fall.clear(); }
    }
    public String save() { StringBuilder s = new StringBuilder().append(rate).append(';').append(seen); for (long[] x : fall) s.append(';').append(x[0]).append(':').append(x[1]); return s.toString(); }
    /** true when something worth saving changed */
    public boolean add(long now, int percent, boolean charging) {
        boolean gap = seen > 0 && (now < seen || now - seen > 12 * HOUR); seen = now;
        if (charging || percent < 0) { boolean had = !fall.isEmpty(); fall.clear(); return had; }
        if (gap || !fall.isEmpty() && percent > last()[1]) fall.clear();
        if (!fall.isEmpty() && percent == last()[1]) return false;
        fall.add(new long[]{now, percent});
        while (fall.size() > 2 && fall.get(1)[1] - percent >= KEEP) fall.remove(0);
        double r = measured(now, percent); if (r > 0) rate = r; return true;
    }
    private long[] last() { return fall.get(fall.size() - 1); }
    private double measured(long now, int percent) {
        if (fall.isEmpty()) return 0; long[] a = fall.get(0); long drop = a[1] - percent; return drop < NEED || now <= a[0] ? 0 : drop * (double) HOUR / (now - a[0]);
    }
    /** hours left, or -1 while it is still being measured */
    public int hours(long now, int percent) {
        double r = rate; if (r <= 0 || percent < 0) return -1;
        // it falls slower now than measured before
        if (!fall.isEmpty()) { long[] a = fall.get(0); if (now > a[0]) { double most = (a[1] - percent + 1) * (double) HOUR / (now - a[0]); if (most < r) r = most; } }
        return (int) Math.min(999, Math.max(0, percent - EMPTY) / r);
    }
}
