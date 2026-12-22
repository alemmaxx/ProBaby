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
}
