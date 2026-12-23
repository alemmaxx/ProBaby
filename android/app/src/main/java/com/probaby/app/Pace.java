package com.probaby.app;

/* How many pictures a second go out. A weak line: 12, each one sharper. Once the picture is clear again it climbs back, 18 then 24;
   a climb that fails makes the next try wait longer, so it does not swing up and down. */
public final class Pace {
    public static final int LOW = 12, MID = 18, TOP = 24;
    private int cap = TOP; private long blurAt = -1, clearAt = -1, upAt = -1_000_000, rest = 5000;
    public int cap() { return cap; }
    /** height of the picture going out (0 = nobody watches), and whether the line holds it back */
    public int step(long now, int height, boolean weak) {
        if (height <= 0) { cap = TOP; blurAt = clearAt = -1; rest = 5000; return cap; }
        if (weak && height <= 360) {
            clearAt = -1; if (blurAt < 0) blurAt = now;
            if (cap > LOW && now - blurAt >= 3000) { rest = now - upAt < 30_000 ? Math.min(rest * 2, 120_000) : 5000; cap = LOW; blurAt = -1; }
            return cap;
        }
        blurAt = -1; if (cap == TOP) return cap;
        if (clearAt < 0) clearAt = now;
        if (now - clearAt >= rest) { cap = cap == LOW ? MID : TOP; upAt = now; clearAt = -1; }
        return cap;
    }
}
