package com.probaby.app;

/* Sees movement in a small grey picture (64x64, upright), about 2-3 times a second.
   Each spot learns its own usual flicker, so fans, curtains and grainy dark pictures fade out;
   a lamp going on or off changes the whole picture and is ignored. Records only, never an alarm. */
public final class MotionDetector {
    public static final int S = 64; private static final int N = S * S;
    private final float[][] ring = new float[3][N]; private int have;   // the last pictures, always the same memory
    private final float[] noise = new float[N];
    private int seen, hits; private volatile boolean moving; private int skip;
    private volatile float x0 = 0, y0 = 0, x1 = 1, y1 = 1;
    public boolean isMoving() { return moving; }
    public synchronized void reset() { have = 0; java.util.Arrays.fill(noise, 0); seen = 0; hits = 0; moving = false; skip = 0; }
    /** the bed area, 0-1 from the top left */
    public void setZone(float a, float b, float c, float d) { x0 = a; y0 = b; x1 = c; y1 = d; }

    public synchronized void feed(byte[] grey) {
        float[] q = ring[0], p = ring[2]; ring[2] = q; ring[0] = ring[1]; ring[1] = p; double m = 0;
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
            int s = 0, n = 0;
            for (int j = Math.max(0, y - 1); j <= Math.min(S - 1, y + 1); j++) for (int i = Math.max(0, x - 1); i <= Math.min(S - 1, x + 1); i++) { s += grey[j * S + i] & 255; n++; }
            p[y * S + x] = s / (float) n; m += p[y * S + x];
        }
        m /= N; for (int i = 0; i < N; i++) p[i] -= (float) m;
        if (have < 2) { have++; return; }
        int all = 0, in = 0, area = 0;
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
            int i = y * S + x; float d = Math.abs(p[i] - q[i]); boolean c = d > 7 + 3 * noise[i];
            noise[i] += (d > noise[i] ? 0.02f : 0.04f) * (d - noise[i]) + (seen < 12 ? 0.3f * (d - noise[i]) : 0);
            if (c) all++;
            float fx = (x + .5f) / S, fy = (y + .5f) / S;
            if (fx >= x0 && fx <= x1 && fy >= y0 && fy <= y1) { area++; if (c) in++; }
        }
        if (seen < 12) { seen++; return; }
        if (all > N * 0.55) { skip = 4; }          // light on/off or the phone was moved
        boolean hit = skip == 0 && in >= Math.max(6, area * 0.012);
        if (skip > 0) skip--;
        hits = ((hits << 1) | (hit ? 1 : 0)) & 0xFF;
        int n = Integer.bitCount(hits);
        if (n >= 4) moving = true; else if (n == 0) moving = false;
    }
}
