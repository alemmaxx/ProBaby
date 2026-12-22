package com.probaby.app;

import java.util.Random;

/* Sleep sounds made by the phone itself: no files, no internet, no copyright.
   1 white noise, 2 rain, 3 womb (heartbeat), 4 lullaby (Brahms, 1868, as a music box). 24000 a second, mono. */
public final class SleepSound {
    public static final int RATE = 24000;
    private final int kind; private final Random r = new Random(); private long n;
    private double p0, p1, p2, brown, slow = 0.5, drop, dropPh, dropF, womb;
    /* note (semitones from C), length in beats; -99 = rest */
    private static final double[][] SONG = {
        {4,.5},{4,.5},{7,1.5},{4,.5},{4,1},{7,2},{4,.5},{7,.5},{12,1},{11,1.5},{9,.5},{9,1},{7,1},{2,.5},{4,.5},{5,1},{2,1},{2,.5},{4,.5},{5,2},{2,.5},{5,.5},
        {11,.5},{9,.5},{7,1},{11,1},{12,2},{0,.5},{0,.5},{12,2},{9,.5},{5,.5},{7,2},{4,.5},{0,.5},{5,1},{7,1},{9,1},{7,2},{0,.5},{0,.5},{12,2},{9,.5},{5,.5},
        {7,2},{4,.5},{0,.5},{5,1},{4,1},{2,1},{0,2},{-99,3}};
    private int note = -1; private long noteAt, noteEnd; private double f;
    public SleepSound(int kind) { this.kind = kind; }

    public void fill(short[] out, int len) {
        for (int i = 0; i < len; i++, n++) {
            double w = r.nextGaussian(), v;
            // soft pink noise
            p0 = 0.99765 * p0 + w * 0.0990460; p1 = 0.96300 * p1 + w * 0.2965164; p2 = 0.57000 * p2 + w * 1.0526913;
            double pink = (p0 + p1 + p2 + w * 0.1848) * 0.05;
            switch (kind) {
                case 2: {
                    if (n % 2400 == 0) slow += 0.04 * (r.nextDouble() - slow);
                    if (r.nextInt(900) == 0) { drop = 0.10 + 0.12 * r.nextDouble(); dropF = 1800 + r.nextInt(2600); dropPh = 0; }
                    drop *= 0.985; dropPh += 2 * Math.PI * dropF / RATE; v = pink * (0.7 + 0.5 * slow) + drop * Math.sin(dropPh); break; }
                case 3: {
                    brown = 0.985 * brown + 0.05 * w; double t = (n % (long) (RATE * 0.95)) / (double) RATE;
                    double b = Math.exp(-t * 16) * Math.sin(2 * Math.PI * 58 * t) + (t > 0.28 ? 0.65 * Math.exp(-(t - 0.28) * 20) * Math.sin(2 * Math.PI * 70 * (t - 0.28)) : 0);
                    womb = 0.9 * womb + 0.1 * (0.75 * b); v = womb + brown * 0.3; break; }
                case 4: {
                    if (n >= noteEnd) { note = (note + 1) % SONG.length; noteAt = n; noteEnd = n + (long) (SONG[note][1] * RATE * 0.72); f = SONG[note][0] < -50 ? 0 : 1046.5 * Math.pow(2, SONG[note][0] / 12); }
                    double t = (n - noteAt) / (double) RATE, e = Math.min(1, t * 200) * Math.exp(-t * 3.2) * Math.min(1, (noteEnd - n) / 240.0);
                    v = f == 0 ? 0 : 0.42 * e * (Math.sin(2 * Math.PI * f * t) + 0.12 * Math.exp(-t * 9) * Math.sin(2 * Math.PI * f * 3.9 * t)); break; }
                default: v = pink;
            }
            out[i] = (short) Math.max(-32767, Math.min(32767, v * 32767));
        }
    }
}
