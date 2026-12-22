package com.probaby.app;

/* Automatic soothing: a cry starts a lullaby; after 45 seconds the song pauses for 15 seconds to listen well.
   Still crying = the alarm rings. A new cry within 3 minutes rings at once, so nobody sings to a baby in need for long. */
public final class Soothe {
    public static final int NONE = 0, SONG = 1, HUSH = 2;
    public static final long PLAY = 45_000, LISTEN = 15_000, SOON = 180_000;
    private int state; private long end, last = Long.MIN_VALUE / 2, cried;      // 0 idle, 1 song, 2 listening, 3 alarm
    public void reset() { state = 0; last = Long.MIN_VALUE / 2; }
    /** busy = a sleep sound chosen by the parent is playing: then the alarm rings as always */
    public int step(long now, boolean crying, boolean busy) {
        if (crying) cried = now;
        switch (state) {
            case 0: if (!crying) return NONE; if (busy || now - last < SOON) { state = 3; return NONE; } state = 1; end = now + PLAY; return SONG;
            case 1: if (now < end) return NONE; state = 2; end = now + LISTEN; cried = 0; return HUSH;
            case 2: if (crying) { state = 3; last = now; return SONG; } if (now >= end) { state = 0; last = now; } return NONE;
            default: if (now - cried > 60_000) { state = 0; last = now; return HUSH; } return NONE;
        }
    }
    public boolean soothing() { return state == 1 || state == 2; }
    /** what the parents' phones are told */
    public boolean alarm(boolean crying) { return state == 3 && crying; }
}
