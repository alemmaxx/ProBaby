package com.probaby.app;

/* Small listeners for two-way talk */
public final class VoiceTools {
    private VoiceTools() {}

    /* Hands-free talk: is the parent speaking right now? The room's own noise is learned.
       While the baby's sound is loud on this phone's speaker, more voice is needed. */
    public static final class Gate {
        private double floor = -60; private long quiet, loud; private volatile boolean speaking; private volatile boolean babyLoud;
        public boolean isSpeaking() { return speaking; }
        public void setBabyLoud(boolean b) { babyLoud = b; }
        public void reset() { floor = -60; quiet = 0; loud = 0; speaking = false; }
        /** returns true when the answer changed */
        public boolean feed(short[] p, int n, int rate, int ch) {
            if (n == 0) return false;
            double e = 0; for (int i = 0; i < n; i++) e += p[i] * (double) p[i];
            double db = 10 * Math.log10(e / n / (32768.0 * 32768.0) + 1e-10); long ms = Math.max(1, 1000L * n / Math.max(1, ch) / rate);
            boolean v = db > Math.max(-46, floor + 11) + (babyLoud && !speaking ? 12 : 0);
            floor += (db < floor ? 0.1 : v ? 0.0004 * ms / 10 : 0.004 * ms / 10) * (db - floor);
            if (v) { loud += ms; quiet = 0; } else { quiet += ms; if (quiet > 60) loud = 0; }
            boolean was = speaking;
            if (!speaking && loud >= 30) speaking = true; else if (speaking && quiet > 800) speaking = false;
            return was != speaking;
        }
    }

    /* Finds the howl that builds up when two phones hear each other: one steady tone, much stronger than the rest */
    public static final class Howl {
        private static final int N = 1024, LO = 13, HI = 256;   // 200-4000 Hz at 16000 a second
        private static final float[] COS = new float[N], WIN = new float[N];
        static { for (int i = 0; i < N; i++) { COS[i] = (float) Math.cos(2 * Math.PI * i / N); WIN[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / N)); } }
        private final float[] b = new float[N]; private int fill, last = -9, run; private float acc; private int cnt;
        public void reset() { fill = 0; run = 0; last = -9; }
        /** true while howling */
        public boolean feed(short[] p, int n, int rate, int ch) {
            int dec = Math.max(1, Math.round(rate / 16000f)) * Math.max(1, ch);
            for (int i = 0; i < n; i++) { acc += p[i]; if (++cnt >= dec) { b[fill++] = acc / cnt / 32768f; acc = 0; cnt = 0; if (fill == N) { fill = 0; frame(); } } }
            return run >= 6;
        }
        private void frame() {
            double tot = 0, best = 0; int at = 0; double[] m = new double[HI + 2];
            for (int i = 0; i < N; i++) tot += b[i] * b[i];
            if (10 * Math.log10(tot / N + 1e-10) < -38) { run = 0; return; }
            double sum = 0;
            for (int k = LO - 1; k <= HI + 1; k++) { double re = 0, im = 0; for (int i = 0; i < N; i++) { float x = b[i] * WIN[i]; int a = k * i & (N - 1); re += x * COS[a]; im += x * COS[(a + 256) & (N - 1)]; } m[k] = re * re + im * im; sum += m[k]; }
            for (int k = LO; k <= HI; k++) if (m[k] > best) { best = m[k]; at = k; }
            double peak = m[at - 1] + m[at] + m[at + 1];
            if (peak > 0.72 * sum && Math.abs(at - last) <= 1) run++; else run = peak > 0.72 * sum ? 1 : 0;
            last = at;
        }
    }
}
