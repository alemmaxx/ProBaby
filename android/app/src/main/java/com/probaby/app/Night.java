package com.probaby.app;

import java.util.*;

/* Sums up one night. Times are seconds; each entry is {start, length}. */
public final class Night {
    public long watched, crying, quiet;      // quiet = the longest time without crying while the camera was on
    public int cries;
    public static Night of(List<long[]> cry, List<long[]> on, long from, long to) {
        Night n = new Night(); List<long[]> o = cut(on, from, to), c = cut(cry, from, to);
        n.cries = c.size(); for (long[] x : c) n.crying += x[1] - x[0];
        for (long[] s : o) {
            n.watched += s[1] - s[0]; long at = s[0];
            for (long[] x : c) { if (x[1] <= s[0] || x[0] >= s[1]) continue; n.quiet = Math.max(n.quiet, x[0] - at); at = Math.max(at, x[1]); }
            n.quiet = Math.max(n.quiet, s[1] - at);
        }
        return n;
    }
    /* when the baby phone was off or asleep between two times it was on, longer than 3 minutes; as {start, end} */
    public static List<long[]> gaps(List<long[]> on, long from, long to) {
        List<long[]> r = new ArrayList<>(), s = new ArrayList<>(on); s.sort(Comparator.comparingLong(x -> x[0])); long end = -1;
        for (long[] x : s) { if (end >= 0 && x[0] - end >= 180) { long a = Math.max(from, end), b = Math.min(to, x[0]); if (b - a >= 180) r.add(new long[]{a, b}); } end = Math.max(end, x[0] + x[1]); }
        return r;
    }
    /* inside the window, in order, overlapping ones joined; as {start, end} */
    private static List<long[]> cut(List<long[]> l, long from, long to) {
        List<long[]> r = new ArrayList<>(); List<long[]> s = new ArrayList<>(l); s.sort(Comparator.comparingLong(x -> x[0]));
        for (long[] x : s) { long a = Math.max(from, x[0]), b = Math.min(to, x[0] + x[1]); if (b <= a) continue;
            if (!r.isEmpty() && a <= r.get(r.size() - 1)[1]) r.get(r.size() - 1)[1] = Math.max(b, r.get(r.size() - 1)[1]); else r.add(new long[]{a, b}); }
        return r;
    }
}
