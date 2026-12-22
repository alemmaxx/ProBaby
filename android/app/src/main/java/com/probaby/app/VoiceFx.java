package com.probaby.app;

/* Clear voice, live (the voice chain of ProMultiCam, plus a fan and air-con filter):
   steady room noise out -> warm tone, no rumble, no harshness -> even loudness -> limiter.
   Works on mono sound in small pieces, in place. Delay: 1024 samples (about 21 ms). */
public final class VoiceFx {
    private static final int N = 1024, H = N / 2, B = N / 2 + 1;
    private final float rate, makeup, most, target, shut; private final Biquad[] cut; private final boolean baby;
    /** the cry check has heard a cry: never turn the line down */
    public volatile boolean crying;
    /** 1 = normal; lower while the two phones hear each other */
    public volatile float duck = 1;
    /** baby = what the parents hear (gentle lift: a quiet room stays quiet), otherwise the parent's own voice */
    public VoiceFx(int rate, boolean baby) {
        this.rate = rate; makeup = baby ? 4 : 9; most = baby ? 9 : 12; target = baby ? -21 : -16; shut = baby ? 0.12f : 0.4f; this.baby = baby;
        // hum of fans, fridges and pumps lies below 200 Hz; a baby never cries that low
        cut = baby ? new Biquad[]{high(230, 0.54), high(230, 1.31)} : new Biquad[]{high(80, 0.54), high(80, 1.31)};
        for (int i = 0; i < N; i++) { win[i] = (float) Math.sin(Math.PI * (i + 0.5) / N); }
        for (int i = 0; i < N / 2; i++) { cos[i] = (float) Math.cos(2 * Math.PI * i / N); sin[i] = (float) Math.sin(2 * Math.PI * i / N); }
        java.util.Arrays.fill(m1, 1e9f); java.util.Arrays.fill(m2, 1e9f); java.util.Arrays.fill(g, 1);
        eq = new Biquad[]{peak(baby ? 500 : 220, 0.8, baby ? 1.5 : 3), peak(3000, 1, 2), peak(6500, 1, -2)};
        turn = Math.max(1, Math.round(2.5f * rate / H));
    }

    /* ---- noise filter ---- */
    private final float[] win = new float[N], cos = new float[N / 2], sin = new float[N / 2], in = new float[N], over = new float[N], out = new float[H], re = new float[N], im = new float[N];
    private final float[] p = new float[B], m1 = new float[B], m2 = new float[B], g = new float[B], old = new float[B], still = new float[B]; private int fill, frames; private final int turn;
    private int hold; private float open = 1;   // between sounds the line is turned down softly
    private float voice;   // how much of this piece is voice, 0-1
    private void block() {
        for (int i = 0; i < N; i++) { re[i] = in[i] * win[i]; im[i] = 0; }
        fft(re, im);
        double sum = 0, kept = 0;
        for (int k = 0; k < B; k++) {
            float pw = re[k] * re[k] + im[k] * im[k]; p[k] = frames == 0 ? pw : 0.8f * p[k] + 0.2f * pw;
            m2[k] = Math.min(m2[k], p[k]); m1[k] = Math.min(m1[k], p[k]);
            if (frames < 25 || voice < 0.3f) still[k] = frames == 0 ? pw : 0.93f * still[k] + 0.07f * pw;      // average of the room while nobody makes a sound
            float noise = Math.max(2.0f * Math.min(m1[k], m2[k]), baby ? Math.min(1.5f * still[k], 9 * Math.min(m1[k], m2[k])) : 0) + 1e-9f, post = pw / noise, prior = 0.96f * old[k] / noise + 0.04f * Math.max(0, post - 1);
            float w = prior / (1 + prior); old[k] = w * w * pw; g[k] = Math.max(0.16f, w);
            if (k * rate / N > 250 && k * rate / N < 5000) { sum += pw; kept += w * w * pw; }
        }
        voice = (float) (kept / (sum + 1e-9)); boolean loud = sum / N > 1e-6;
        if (crying || voice > (hold > 0 ? 0.30f : 0.42f) && loud) { hold = Math.round(1.0f * rate / H); } else { if (hold > 0) hold--; }
        if (++frames % turn == 0) { System.arraycopy(m2, 0, m1, 0, B); System.arraycopy(p, 0, m2, 0, B); }   // the quietest of the last 2.5-5 s is the room
        for (int k = 0; k < B; k++) { float a = k == 0 || k == B - 1 ? g[k] : (g[k - 1] + 2 * g[k] + g[k + 1]) / 4; re[k] *= a; im[k] *= a; if (k > 0 && k < N / 2) { re[N - k] = re[k]; im[N - k] = -im[k]; } }
        for (int i = 0; i < N; i++) im[i] = -im[i];
        fft(re, im);
        for (int i = 0; i < N; i++) over[i] += re[i] / N * win[i];
        System.arraycopy(over, 0, out, 0, H); System.arraycopy(over, H, over, 0, H); java.util.Arrays.fill(over, H, N, 0);
        System.arraycopy(in, H, in, 0, H);
    }
    private void fft(float[] r, float[] q) {
        for (int i = 1, j = 0; i < N; i++) { int b = N >> 1; for (; (j & b) != 0; b >>= 1) j ^= b; j ^= b; if (i < j) { float t = r[i]; r[i] = r[j]; r[j] = t; t = q[i]; q[i] = q[j]; q[j] = t; } }
        for (int len = 2; len <= N; len <<= 1) { int h = len / 2, st = N / len;
            for (int i = 0; i < N; i += len) for (int k = 0; k < h; k++) { float c = cos[k * st], s = -sin[k * st], a = r[i + k + h], b = q[i + k + h], x = a * c - b * s, y = a * s + b * c;
                r[i + k + h] = r[i + k] - x; q[i + k + h] = q[i + k] - y; r[i + k] += x; q[i + k] += y; } }
    }

    /* ---- tone and loudness ---- */
    private static final class Biquad { final float b0, b1, b2, a1, a2; float x1, x2, y1, y2;
        Biquad(double b0, double b1, double b2, double a0, double a1, double a2) { this.b0 = (float) (b0 / a0); this.b1 = (float) (b1 / a0); this.b2 = (float) (b2 / a0); this.a1 = (float) (a1 / a0); this.a2 = (float) (a2 / a0); }
        float run(float x) { float y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2; x2 = x1; x1 = x; y2 = y1; y1 = y; return y; } }
    private Biquad high(double f, double q) { double w = 2 * Math.PI * f / rate, c = Math.cos(w), al = Math.sin(w) / (2 * q); return new Biquad((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al); }
    private Biquad peak(double f, double q, double db) { double a = Math.pow(10, db / 40), w = 2 * Math.PI * Math.min(f, rate * 0.45) / rate, c = Math.cos(w), al = Math.sin(w) / (2 * q); return new Biquad(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a); }
    private final Biquad[] eq;
    private float env, agc, avg = 1e-4f, lim = 1;
    private float coef(double ms) { return (float) Math.exp(-1 / (rate * ms / 1000)); }
    private static float db(float x) { return (float) (20 * Math.log10(x + 1e-9)); }
    private float gain = 1;
    public void run(short[] s, int n) {
        float atk = coef(6), rel = coef(160), mean = coef(300), lr = coef(80), move = (float) Math.exp(-16 / (rate * 0.8)), glide = coef(4), up = coef(6), down = coef(250);
        for (int i = 0; i < n; i++) {
            float y = s[i] / 32768f; for (Biquad b : cut) y = b.run(y); in[H + fill] = y; float x = out[fill]; if (++fill == H) { fill = 0; block(); }
            for (Biquad b : eq) x = b.run(x);
            float ax = Math.abs(x); env = ax > env ? atk * env + (1 - atk) * ax : rel * env + (1 - rel) * ax;
            avg = mean * avg + (1 - mean) * x * x;
            if (i % 16 == 0) {
                float l = db(env), o = l + 26, comp = o > 0 ? -o * 0.6f : 0, rms = (float) (10 * Math.log10(avg + 1e-12));
                if (hold > 0 && voice > 0.5f && rms > -58) agc = move * agc + (1 - move) * Math.max(-10, Math.min(most, target - (rms + makeup + comp)));   // learns only while there is a voice
                next = (float) Math.pow(10, (comp + makeup + agc) / 20);
            }
            gain = glide * gain + (1 - glide) * next; float want = (hold > 0 ? 1 : shut) * duck; open = want > open ? up * open + (1 - up) * want : down * open + (1 - down) * want; x *= gain * open;
            float need = Math.abs(x) > 0.9f ? 0.9f / Math.abs(x) : 1; lim = need < lim ? need : lr * lim + (1 - lr) * need; x *= Math.min(lim, need);
            s[i] = (short) (x * 32767);
        }
    }
    private float next = 1;
}
