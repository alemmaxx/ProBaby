package com.probaby.app;

import java.io.*;
import java.util.*;

/* A recording that is still on the other phone, read while it arrives. The player may ask for any place
   (the index of a video is at its end); what is waited for comes first, then the part after it, then the rest. */
public final class Chunks {
    public interface Ask { void get(long offset); }
    public static long now() { return System.nanoTime() / 1_000_000; }
    public static final int SIZE = 40_000;
    private final RandomAccessFile f; private final long size; private final int window, n; private final Ask ask;
    private final BitSet have = new BitSet(); private final LinkedHashMap<Integer, Long> out = new LinkedHashMap<>(); private final TreeSet<Integer> urgent = new TreeSet<>();
    private final int[] first;      // the start and the end (where the index is) are needed before anything can play
    private int at, count; private boolean closed; private long last;
    public Chunks(File file, long size, int window, long now, Ask ask) throws IOException { f = new RandomAccessFile(file, "rw"); f.setLength(size); this.size = size; this.window = window; this.ask = ask; n = (int) ((size + SIZE - 1) / SIZE); last = now; first = n < 5 ? new int[0] : new int[]{0, n - 1, n - 2}; }
    private int len(int b) { return (int) Math.min(SIZE, size - (long) b * SIZE); }

    /** asks for the next pieces; call again now and then, so lost ones are asked for again */
    public void pump(long now) {
        ArrayList<Long> go = new ArrayList<>();
        synchronized (this) {
            if (closed) return;
            out.values().removeIf(t -> now - t > 6000);
            for (int b : urgent) if (!have.get(b) && !out.containsKey(b) && out.size() < window + 3) { out.put(b, now); go.add((long) b * SIZE); }   // the player waits for these: no queueing
            while (out.size() < window) { int b = next(); if (b < 0) break; out.put(b, now); go.add((long) b * SIZE); }
        }
        for (long o : go) ask.get(o);
    }
    private int next() {
        for (int b : urgent) if (!have.get(b) && !out.containsKey(b)) return b;
        for (int b : first) if (!have.get(b) && !out.containsKey(b)) return b;
        for (int i = 0; i < n; i++) { int b = (at + i) % n; if (!have.get(b) && !out.containsKey(b)) return b; }
        return -1;
    }
    /** a piece has arrived; anything that does not fit exactly is ignored */
    public void got(long o, byte[] d, long now) throws IOException {
        synchronized (this) {
            int b = (int) (o / SIZE); if (closed || o % SIZE != 0 || o < 0 || b >= n || d.length != len(b)) return;
            out.remove(b); last = now;
            if (!have.get(b)) { f.seek(o); f.write(d); have.set(b); count++; urgent.remove(b); notifyAll(); }
        }
        pump(now);
    }
    public synchronized boolean done() { return count == n; }
    public synchronized int percent() { return n == 0 ? 100 : (int) (count * 100L / n); }
    public synchronized long lastAt() { return last; }
    public synchronized void close() { closed = true; notifyAll(); try { f.close(); } catch (IOException e) {} }

    /** one reader (one player) */
    public final class Reader {
        private boolean off;
        public long size() { return size; }
        public void stop() { synchronized (Chunks.this) { off = true; Chunks.this.notifyAll(); } }
        /** waits until that part is here; -1 at the end */
        public int read(long p, byte[] b, int o, int l) throws IOException {
            if (l == 0) return 0; if (p >= size || p < 0) return -1;
            int k = (int) (p / SIZE); boolean ask = false;
            synchronized (Chunks.this) { if (!have.get(k)) { urgent.add(k); ask = true; } at = k; }
            if (ask) pump(now());
            synchronized (Chunks.this) {
                while (!have.get(k) && !off && !closed) try { Chunks.this.wait(1000); } catch (InterruptedException e) { throw new InterruptedIOException(); }
                if (off || closed) throw new IOException("closed");
                int m = (int) Math.min(l, Math.min((long) (k + 1) * SIZE, size) - p); f.seek(p); f.readFully(b, o, m); return m;
            }
        }
    }
}
