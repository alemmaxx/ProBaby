package com.probaby.app;

import static org.junit.Assert.*;
import java.util.Random;
import org.junit.Test;

public class LogicTest {
    static final int R = 48000;
    /* harmonic voice with pitch f, wobble, amplitude, on/off breaths; plus background noise */
    static short[] voice(double sec, double f, double amp, double on, double off, double noise) {
        short[] o = new short[(int) (sec * R)]; Random r = new Random(4); double ph = 0;
        for (int i = 0; i < o.length; i++) {
            double t = i / (double) R, cyc = t % (on + off);
            ph += 2 * Math.PI * f * (1 + 0.12 * Math.sin(2 * Math.PI * 0.9 * t) + 0.01 * Math.sin(2 * Math.PI * 6 * t)) / R;
            double v = 0; for (int h = 1; h <= 6; h++) v += Math.sin(ph * h) / h;
            o[i] = (short) Math.max(-32767, Math.min(32767, 32767 * ((cyc < on ? amp * v * 0.6 : 0) + noise * r.nextGaussian())));
        }
        return o;
    }
    static boolean ever(CryDetector d, short[] p) {
        boolean any = false; short[] b = new short[480];
        for (int i = 0; i + 480 <= p.length; i += 480) { System.arraycopy(p, i, b, 0, 480); d.feed(b, 480, R, 1); any |= d.isCrying(); }
        return any;
    }
    static CryDetector quiet(int s) { CryDetector d = new CryDetector(); d.setSensitivity(s); assertFalse(ever(d, voice(10, 400, 0, 1, 0, 0.001))); return d; }

    @Test public void cryIsHeard() {
        assertTrue(ever(quiet(1), voice(8, 420, 0.15, 1.0, 0.5, 0.001)));
        assertTrue(ever(quiet(1), voice(8, 330, 0.06, 0.9, 0.6, 0.002)));
        assertTrue(ever(quiet(1), voice(8, 550, 0.10, 1.1, 0.7, 0.003)));
        assertTrue(ever(quiet(2), voice(8, 450, 0.02, 1.0, 0.5, 0.001)));
    }
    @Test public void cryStops() { CryDetector d = quiet(1); assertTrue(ever(d, voice(8, 420, 0.15, 1.0, 0.5, 0.001))); ever(d, voice(6, 420, 0, 1, 0, 0.001)); assertFalse(d.isCrying()); }
    @Test public void adultTalkIsIgnored() {
        assertFalse(ever(quiet(1), voice(15, 120, 0.10, 0.6, 0.2, 0.001)));
        assertFalse(ever(quiet(1), voice(15, 200, 0.10, 0.6, 0.2, 0.001)));
    }
    @Test public void loudTalkNearThePhoneIsIgnored() {
        for (int s = 0; s < 3; s++) for (double f : new double[]{110, 160, 210}) for (double a : new double[]{0.2, 0.5, 0.9}) if (ever(quiet(s), voice(20, f, a, 0.6, 0.2, 0.001))) throw new AssertionError("talk " + s + " " + f + " " + a);
    }
    @Test public void fanIsIgnored() { assertFalse(ever(quiet(1), voice(60, 400, 0, 1, 0, 0.03))); assertFalse(ever(quiet(2), voice(60, 400, 0, 1, 0, 0.03))); }
    @Test public void shortCoughIsIgnored() { assertFalse(ever(quiet(1), voice(10, 400, 0.3, 0.4, 20, 0.001))); }
    @Test public void cryOverFanIsHeard() { CryDetector d = quiet(1); ever(d, voice(60, 400, 0, 1, 0, 0.012)); assertTrue(ever(d, voice(8, 420, 0.2, 1.0, 0.5, 0.012))); }

    @Test public void wire() throws Exception {
        byte[] k = Wire.unb64(Wire.random(16));
        Wire s = new Wire(k, "a", "b", true), c = new Wire(k, "a", "b", false);
        String m1 = c.seal("hai"), m2 = c.seal("dua");
        assertEquals("hai", s.open(m1));
        try { s.open(m1); fail("replay"); } catch (java.security.GeneralSecurityException ok) {}
        assertEquals("dua", s.open(m2));
        assertEquals("x", c.open(s.seal("x")));
        Wire bad = new Wire(Wire.unb64(Wire.random(16)), "a", "b", false);
        try { new Wire(k, "a", "b", true).open(bad.seal("hai")); fail("wrong key"); } catch (java.security.GeneralSecurityException ok) {}
    }

    /* grainy room picture with an optional blob (the baby's arm) */
    static byte[] room(Random r, int light, double grain, int bx, int by, int size) {
        byte[] g = new byte[64 * 64];
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
            double v = light + 25 * Math.sin(x * 0.2) + 15 * Math.cos(y * 0.15) + grain * r.nextGaussian();
            if (x >= bx && x < bx + size && y >= by && y < by + size) v += 45;
            g[y * 64 + x] = (byte) (int) Math.max(0, Math.min(255, v)); }
        return g;
    }
    static boolean run(MotionDetector d, int n, java.util.function.IntFunction<byte[]> f) { boolean any = false; for (int i = 0; i < n; i++) { d.feed(f.apply(i)); any |= d.isMoving(); } return any; }
    @Test public void movement() {
        Random r = new Random(2);
        for (double grain : new double[]{2, 8}) {
            MotionDetector d = new MotionDetector();
            assertFalse(run(d, 200, i -> room(r, 90, grain, -99, 0, 0)));                       // sleeping
            assertTrue(run(d, 12, i -> room(r, 90, grain, 20 + (i * 5) % 20, 30, 10)));         // arm moves
            run(d, 20, i -> room(r, 90, grain, -99, 0, 0)); assertFalse(d.isMoving());          // still again
            assertFalse(run(d, 30, i -> room(r, 150, grain, -99, 0, 0)));                       // lamp on
            d.setZone(0.5f, 0.5f, 1f, 1f);
            assertFalse(run(d, 20, i -> room(r, 150, grain, 2 + (i * 5) % 15, 5, 10)));         // outside the bed
            assertTrue(run(d, 12, i -> room(r, 150, grain, 36 + (i * 5) % 15, 45, 10)));        // in the bed
        }
    }

    /* the phone's own sleep sound as its microphone hears it (rms gain g), with a crying baby mixed in or not */
    static short[] sleep(int kind, double sec, double g, short[] cry) {
        SleepSound s = new SleepSound(kind); short[] h = new short[(int) (sec * 24000)]; s.fill(h, h.length); short[] o = new short[h.length * 2];
        Random r = new Random(1); double fade = 0;
        for (int i = 0; i < o.length; i++) { fade = Math.min(1, i / (48000.0 * 20)); double v = h[i / 2] * g * fade + 30 * r.nextGaussian() + (cry != null && i < cry.length ? cry[i] : 0); o[i] = (short) Math.max(-32767, Math.min(32767, v)); }
        return o;
    }
    @Test public void sleepSoundsAreNotCrying() {
        for (int k = 1; k <= 4; k++) for (int sens = 1; sens <= 2; sens++) for (double g : new double[]{0.05, 0.2, 0.5})
{ CryDetector q = quiet(sens); q.setOwnSound(true); if (ever(q, sleep(k, 90, g, null))) throw new AssertionError("sound " + k + " sens " + sens + " gain " + g); }
    }
    @Test public void cryOverSleepSounds() {
        for (int k = 1; k <= 4; k++) {
            CryDetector d = quiet(1); d.setOwnSound(true); ever(d, sleep(k, 60, 0.12, null));
            short[] c = voice(8, 430, 0.2, 1.0, 0.5, 0.001), s = sleep(k, 30, 0.12, null), m = new short[c.length];
            for (int i = 0; i < m.length; i++) m[i] = (short) Math.max(-32767, Math.min(32767, c[i] + s[s.length - m.length + i]));
            if (!ever(d, m)) throw new AssertionError("cry lost under sound " + k);
        }
    }
    @Test public void lowHumIsIgnored() { for (double f : new double[]{50, 60, 100}) { short[] h = new short[R * 20]; for (int i = 0; i < h.length; i++) h[i] = (short) (1500 * Math.sin(2 * Math.PI * f * i / R)); assertFalse(ever(quiet(1), h)); } }

    static boolean howls(short[] p) { VoiceTools.Howl h = new VoiceTools.Howl(); boolean any = false; short[] b = new short[480]; for (int i = 0; i + 480 <= p.length; i += 480) { System.arraycopy(p, i, b, 0, 480); any |= h.feed(b, 480, R, 1); } return any; }
    @Test public void howl() {
        Random r = new Random(5);
        for (double f : new double[]{430, 790, 1630, 2900}) { short[] h = new short[R * 3]; for (int i = 0; i < h.length; i++) h[i] = (short) (Math.min(1, i / (double) R) * 9000 * Math.sin(2 * Math.PI * f * i / R) + 200 * r.nextGaussian()); assertTrue(howls(h)); }
        for (double f : new double[]{120, 200, 260, 420}) assertFalse(howls(voice(12, f, 0.12, 0.7, 0.2, 0.002)));      // talking and crying are not howls
        assertFalse(howls(voice(5, 400, 0, 1, 0, 0.05)));
    }
    @Test public void handsFreeTalk() {
        VoiceTools.Gate g = new VoiceTools.Gate(); short[] b = new short[480];
        short[][] parts = {voice(4, 150, 0, 1, 0, 0.002), voice(4, 150, 0.10, 0.6, 0.25, 0.002), voice(3, 150, 0, 1, 0, 0.002)}; boolean[] want = {false, true, false};
        for (int q = 0; q < 3; q++) { int on = 0, n = 0; for (int i = 0; i + 480 <= parts[q].length; i += 480) { System.arraycopy(parts[q], i, b, 0, 480); g.feed(b, 480, R, 1); if (i > R * 1.2) { n++; if (g.isSpeaking()) on++; } }
            double share = on / (double) n; if (want[q] ? share < 0.97 : share > 0.02) throw new AssertionError("part " + q + " speaking " + share); }
        g.reset(); int first = -1; short[] v = parts[1]; for (int i = 0; i + 480 <= R * 3; i += 480) { short[] z = voice(0.01, 150, 0, 1, 0, 0.002); g.feed(z, 480, R, 1); }
        for (int i = 0; i + 480 <= v.length && first < 0; i += 480) { System.arraycopy(v, i, b, 0, 480); g.feed(b, 480, R, 1); if (g.isSpeaking()) first = i / 48; } assertTrue(first >= 0 && first <= 60);   // opens within 60 ms
    }

    static double db(short[] p, double from, double to) { double e = 0; int a = (int) (from * R), b = (int) (to * R); for (int i = a; i < b; i++) e += p[i] * (double) p[i]; return 10 * Math.log10(e / (b - a) / 1073741824.0 + 1e-10); }
    static short[] fx(short[] p, boolean baby) { VoiceFx f = new VoiceFx(R, baby); short[] o = p.clone(), b = new short[480]; for (int i = 0; i + 480 <= o.length; i += 480) { System.arraycopy(o, i, b, 0, 480); f.run(b, 480); System.arraycopy(b, 0, o, i, 480); } return o; }
    @Test public void clearVoice() {
        for (boolean baby : new boolean[]{true, false}) {
            short[] fan = fx(voice(12, 200, 0, 1, 0, 0.02), baby); if (db(fan, 8, 12) > -40) throw new AssertionError("fan " + db(fan, 8, 12));        // was -34
            short[] far = fx(voice(16, 200, 0.02, 0.7, 0.3, 0.001), baby); double l = db(far, 10, 16); if (l < (baby ? -34 : -29) || l > -10) throw new AssertionError("far voice " + l);   // was about -42
            short[] near = fx(voice(10, 200, 0.9, 0.7, 0.3, 0.001), baby); for (short v : near) if (Math.abs(v) > 30000) throw new AssertionError("too loud " + v);
        }
    }

    /* a video of 33 pieces: played from its end and its start while pieces come late, get lost or are wrong */
    @Test public void playWhileLoading() throws Exception {
        final byte[] v = new byte[Chunks.SIZE * 32 + 777]; new Random(3).nextBytes(v); java.io.File f = java.io.File.createTempFile("pbx", "x"); f.delete();
        final java.util.concurrent.LinkedBlockingQueue<Long> q = new java.util.concurrent.LinkedBlockingQueue<>(); final java.util.List<Long> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        final Chunks c = new Chunks(f, v.length, 4, Chunks.now(), o -> { asked.add(o); q.add(o); }); c.pump(Chunks.now());
        Thread t = new Thread(() -> { try { boolean bad = false; while (!c.done()) { Long o = q.poll(5, java.util.concurrent.TimeUnit.SECONDS); if (o == null) return; Thread.sleep(5);
            if (!bad && o == 9L * Chunks.SIZE) { bad = true; q.add(o); c.got(o, new byte[10], Chunks.now()); continue; }        // a broken piece is not used
            c.got(o, java.util.Arrays.copyOfRange(v, o.intValue(), (int) Math.min(v.length, o + Chunks.SIZE)), Chunks.now()); } } catch (Exception e) {} }); t.start();
        Chunks.Reader r = c.new Reader(); byte[] b = new byte[600]; long from = System.nanoTime();
        assertEquals(500, r.read(v.length - 500, b, 0, 600)); assertArrayEquals(java.util.Arrays.copyOfRange(v, v.length - 500, v.length), java.util.Arrays.copyOf(b, 500));
        if (asked.size() >= 14) throw new AssertionError("the end must come first"); assertFalse(c.done()); assertEquals(-1, r.read(v.length, b, 0, 10));
        byte[] all = new byte[v.length]; int p = 0; while (p < all.length) { int n = r.read(p, all, p, Math.min(9000, all.length - p)); p += n; } assertArrayEquals(v, all);
        t.join(5000); assertTrue(c.done()); assertEquals(100, c.percent()); assertArrayEquals(v, java.nio.file.Files.readAllBytes(f.toPath())); c.close();
        try { r.read(0, b, 0, 5); fail("closed"); } catch (java.io.IOException ok) {}
        java.util.List<Long> again = new java.util.ArrayList<>(); Chunks d = new Chunks(f, v.length, 4, 0, again::add); d.pump(0); assertEquals(4, again.size()); d.pump(3000); assertEquals(4, again.size()); d.pump(7000); assertEquals(8, again.size()); d.close(); f.delete();
    }

    /* the loud hum heard on the parent phone: a fan at 156 Hz must not be made louder; a cry over it must be loud */
    @Test public void fanHumIsRemoved() {
        short[] hum = new short[R * 14]; Random r = new Random(8);
        for (int i = 0; i < hum.length; i++) { double t = i / (double) R, a = 1 + 0.6 * Math.sin(4.4 * t); hum[i] = (short) (32767 * (0.03 * a * (Math.sin(2 * Math.PI * 156 * t) + 0.3 * Math.sin(2 * Math.PI * 312 * t)) + 0.004 * r.nextGaussian())); }
        double in = db(hum, 7, 14), out = db(fx(hum, true), 7, 14); if (out > in - 8) throw new AssertionError("hum " + in + " -> " + out);
        short[] c = voice(14, 420, 0.06, 1, 0.5, 0); for (int i = 0; i < c.length; i++) c[i] += hum[i];
        double cry = db(fx(c, true), 7, 14); if (cry < -30) throw new AssertionError("cry " + cry);
    }

    @Test public void sootheThenRing() {
        // still crying when the song pauses: rings after 45-60 s and not before
        Soothe q = new Soothe(); long rang = -1; int songs = 0, hush = 0;
        for (long n = 0; n < 90_000; n += 350) { boolean c = n > 5000; int a = q.step(n, c, false); if (a == Soothe.SONG) songs++; if (a == Soothe.HUSH) hush++; if (q.alarm(c) && rang < 0) rang = n; }
        assertTrue(rang > 49_000 && rang < 66_000); assertEquals(2, songs); assertEquals(1, hush);
        // the song helped: no alarm; a new cry soon after rings at once; much later it sings again
        q = new Soothe(); boolean any = false; for (long n = 0; n < 100_000; n += 350) { boolean c = n > 5000 && n < 20_000; q.step(n, c, false); any |= q.alarm(c); } assertFalse(any); assertFalse(q.soothing());
        q.step(120_000, true, false); assertTrue(q.alarm(true)); for (long n = 120_350; n < 200_000; n += 350) q.step(n, false, false);
        assertEquals(Soothe.SONG, q.step(600_000, true, false)); assertFalse(q.alarm(true));
        // the parent's own sleep sound is playing: rings as always
        q = new Soothe(); q.step(0, true, true); assertTrue(q.alarm(true));
    }

    @Test public void paceClimbsBack() {
        // battery: measured, then judged; a worn one gets a shorter answer by itself
        long H = 3_600_000L; Fuel f = new Fuel(""); for (int i = 0; i <= 2; i++) f.add(1000 + i * H * 10 / 7, 100 - i, false); assertEquals(-1, f.hours(1000 + 3 * H, 98));
        for (int i = 3; i <= 20; i++) f.add(1000 + i * H * 10 / 7, 100 - i, false); int d = f.hours(1000 + 20 * H * 10 / 7, 80); assertTrue(d >= 108 && d <= 111);
        f = new Fuel(f.save()); assertEquals(d, f.hours(1000 + 20 * H * 10 / 7, 80)); long n0 = 1000 + 20 * H * 10 / 7;
        for (int i = 1; i <= 12; i++) f.add(n0 + i * H / 10, 80 - i, false); int w = f.hours(n0 + 12 * H / 10, 68); assertTrue(w >= 5 && w <= 7);
        assertTrue(f.hours(n0 + 12 * H / 10 + 5 * H, 68) > w); assertTrue(f.add(n0 + 20 * H, 90, true)); assertTrue(f.hours(n0 + 21 * H, 100) > 0); f.add(n0 + 22 * H, 100, false); f.add(n0 + 23 * H, 60, false); f.add(n0 + 24 * H, 90, false); assertFalse(f.add(n0 + 24 * H + 1, 90, false));
        assertEquals(-1, new Fuel("rubbish;x").hours(5, 50)); assertEquals(0, new Fuel("0.7;1").hours(5, 2));
        Pace p = new Pace(); long t = 0; for (; t < 4000; t += 500) p.step(t, 180, true); assertEquals(12, p.cap());
        // clear at 540 again, although the line still holds it a little
        long c = t; for (; t < c + 5500; t += 500) p.step(t, 540, true); assertEquals(18, p.cap());
        c = t; for (; t < c + 5500; t += 500) p.step(t, 540, true); assertEquals(24, p.cap());
        // a climb that was too early: down again, and the next try waits longer
        c = t; for (; t < c + 4000; t += 500) p.step(t, 270, true); assertEquals(12, p.cap());
        c = t; for (; t < c + 7000; t += 500) p.step(t, 540, false); assertEquals(12, p.cap()); for (; t < c + 11000; t += 500) p.step(t, 540, false); assertEquals(18, p.cap());
        assertEquals(24, p.step(t, 0, false));
    }

    @Test public void nightReport() {
        java.util.List<long[]> cry = java.util.Arrays.asList(new long[]{5000, 300}, new long[]{20000, 600}, new long[]{90000, 60}), on = java.util.Arrays.asList(new long[]{1000, 10000}, new long[]{15000, 30000});
        Night n = Night.of(cry, on, 2000, 40000);
        assertEquals(2, n.cries); assertEquals(900, n.crying); assertEquals(9000 + 25000, n.watched); assertEquals(40000 - 20600, n.quiet);
        java.util.List<long[]> gp = Night.gaps(java.util.Arrays.asList(new long[]{0, 1000}, new long[]{1100, 900}, new long[]{5000, 100}, new long[]{9000, 10}), 500, 8000);
        assertEquals(2, gp.size()); assertEquals(2000, gp.get(0)[0]); assertEquals(5000, gp.get(0)[1]); assertEquals(5100, gp.get(1)[0]); assertEquals(8000, gp.get(1)[1]); assertEquals(0, Night.gaps(new java.util.ArrayList<>(), 0, 9).size());
        n = Night.of(cry, new java.util.ArrayList<>(), 0, 40000); assertEquals(0, n.watched); assertEquals(0, n.quiet);
    }
}
