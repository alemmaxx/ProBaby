package com.probaby.app;

/* Listens for crying, on the phone itself. A cry is loud, high-pitched (about 250-700 Hz) and goes on
   for seconds with short breaths. Adult talk is lower; fans and white noise have no pitch and are learned
   as the room's background. Very loud sound of any kind also counts. */
public final class CryDetector {
    private static final int N = 1024, RATE = 16000, WIN = 62;   // 64 ms pieces, 4 second window
    private final float[] buf = new float[N]; private int fill;
    private final boolean[] hits = new boolean[WIN]; private int at, count, seen;
    private float floor = -55, acc; private int accN;
    private volatile int sens = 1; private volatile boolean crying; private volatile int level;

    /** 0 = low, 1 = medium, 2 = high */
    public void setSensitivity(int s) { sens = Math.max(0, Math.min(2, s)); }
    /** this phone is playing a sleep sound itself: "very loud" alone is no longer a sign */
    private volatile boolean own; public void setOwnSound(boolean o) { own = o; }
    public boolean isCrying() { return crying; }
    /** loudness for the meter, 0-100 */
    public int level() { return level; }
    public void reset() { fill = 0; count = 0; seen = 0; at = 0; java.util.Arrays.fill(hits, false); crying = false; level = 0; }

    public void feed(short[] pcm, int n, int rate, int channels) {
        int dec = Math.max(1, Math.round(rate / (float) RATE)) * Math.max(1, channels);
        for (int i = 0; i < n; i++) {
            acc += pcm[i]; 
            if (++accN >= dec) { buf[fill++] = acc / accN / 32768f; acc = 0; accN = 0; if (fill == N) { fill = 0; frame(); } }
        }
    }

    private void frame() {
        double mean = 0; for (float v : buf) mean += v; mean /= N;
        double e = 0; for (int i = 0; i < N; i++) { buf[i] -= (float) mean; e += buf[i] * buf[i]; }
        float db = (float) (10 * Math.log10(e / N + 1e-10));
        level = Math.max(0, Math.min(100, Math.round((db + 60) * 2)));
        float min = sens == 0 ? -30 : sens == 1 ? -38 : -46, over = sens == 0 ? 15 : sens == 1 ? 11 : 8;
        boolean hit = false, tone = false;
        if (db > min && db > floor + over) hit = (tone = pitched()) || (db > (own ? -12 : -22) && db > floor + 24);
        // loud but without a pitch (vacuum cleaner, own sleep sound): slowly gets used to it as well
        if (!hit || !tone) floor += (db < floor ? 0.2f : hit ? 0.002f : 0.004f) * (db - floor);
        if (hits[at]) count--;
        hits[at] = hit; if (hit) count++;
        at = (at + 1) % WIN; if (seen < WIN) seen++;
        if (!crying && count >= WIN * (own ? 0.55 : 0.4)) crying = true; else if (crying && count < WIN * 0.12) crying = false;
    }

    /* strong repeat at 250-700 Hz: not an overtone of a lower (adult) voice, not a low hum or heartbeat,
       and not a higher music-box tone */
    private final double[] c = new double[202];
    private boolean pitched() {
        for (int lag = 7; lag <= 201; lag++) {
            double s = 0, a = 0, b = 0;
            for (int i = 0; i + lag < N; i += 2) { double x = buf[i], y = buf[i + lag]; s += x * y; a += x * x; b += y * y; }
            c[lag] = s / Math.sqrt(a * b + 1e-12);
        }
        double hi = 0, lo = 0, top = 0, dip = 1, low = 1; 
        for (int lag = 8; lag <= 200; lag++) {
            boolean peak = c[lag] >= c[lag - 1] && c[lag] >= c[lag + 1];
            if (lag < 23) { if (peak) top = Math.max(top, c[lag]); low = Math.min(low, c[lag]); }
            else if (lag <= 64) { low = Math.min(low, c[lag]); if (peak && c[lag] > hi) { hi = c[lag]; dip = low; } }
            else lo = Math.max(lo, c[lag]);
        }
        return hi > 0.5 && lo < hi + 0.12 && dip < hi - 0.25 && top < hi - 0.04;
    }
}
