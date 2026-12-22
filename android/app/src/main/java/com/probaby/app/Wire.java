package com.probaby.app;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/* Locks every message between the two phones with the key from the QR code, so another
   phone on the same WiFi can neither listen in nor pretend to be the baby phone.
   Both sides give a fresh random number and every message is numbered: old messages cannot be replayed. */
public final class Wire {
    private static final SecureRandom RND = new SecureRandom();
    private final SecretKeySpec key; private final String session; private final boolean server;
    private long out, in;

    public Wire(byte[] key, String serverNonce, String clientNonce, boolean server) {
        this.key = new SecretKeySpec(key, "AES"); this.session = serverNonce + "|" + clientNonce; this.server = server;
    }
    public static String random(int bytes) { byte[] b = new byte[bytes]; RND.nextBytes(b); return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
    public static byte[] unb64(String s) { return Base64.getUrlDecoder().decode(s); }

    private byte[] aad(boolean fromServer, long n) { return (session + "|" + (fromServer ? "S" : "C") + n).getBytes(StandardCharsets.UTF_8); }

    public synchronized String seal(String text) throws GeneralSecurityException {
        byte[] iv = new byte[12]; RND.nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        c.updateAAD(aad(server, out++));
        byte[] ct = c.doFinal(text.getBytes(StandardCharsets.UTF_8));
        byte[] all = Arrays.copyOf(iv, 12 + ct.length); System.arraycopy(ct, 0, all, 12, ct.length);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(all);
    }
    public String open(String line) throws GeneralSecurityException {
        byte[] all = Base64.getUrlDecoder().decode(line);
        if (all.length < 28) throw new GeneralSecurityException("short");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, all, 0, 12));
        c.updateAAD(aad(!server, in));
        String t = new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        in++;
        return t;
    }
}
