package com.tradewise.security.crypto;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** RFC 6238 TOTP, 6 digits, 30-second step, HMAC-SHA1, as used by broker authenticator apps. */
public final class Totp {

    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final int DIGITS = 6;
    private static final int STEP_SECONDS = 30;

    private Totp() {
    }

    public static String code(byte[] secret, Instant time) {
        long counter = time.getEpochSecond() / STEP_SECONDS;
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret, "HmacSHA1"));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(counter).array());
            int offset = hash[hash.length - 1] & 0x0f;
            int binary = ((hash[offset] & 0x7f) << 24)
                    | ((hash[offset + 1] & 0xff) << 16)
                    | ((hash[offset + 2] & 0xff) << 8)
                    | (hash[offset + 3] & 0xff);
            return String.format(Locale.ROOT, "%0" + DIGITS + "d", binary % 1_000_000);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA1 is unavailable", e);
        }
    }

    /** Decodes an authenticator-app secret. Padding and spaces are optional. */
    public static byte[] decodeBase32(String secret) {
        String cleaned = secret.replace(" ", "").replace("=", "").toUpperCase(Locale.ROOT);
        int buffer = 0;
        int bits = 0;
        byte[] out = new byte[cleaned.length() * 5 / 8];
        int written = 0;
        for (int i = 0; i < cleaned.length(); i++) {
            int value = BASE32.indexOf(cleaned.charAt(i));
            if (value < 0) {
                throw new IllegalArgumentException("TOTP secret is not valid base32");
            }
            buffer = (buffer << 5) | value;
            bits += 5;
            if (bits >= 8) {
                bits -= 8;
                out[written++] = (byte) ((buffer >> bits) & 0xff);
            }
        }
        return written == out.length ? out : Arrays.copyOf(out, written);
    }
}
