package com.tradewise.security.crypto;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** AES-256-GCM. The stored form is a 12-byte nonce followed by the ciphertext and tag. */
public final class SecretBox {

    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    public SecretBox(byte[] key) {
        if (key.length != 32) {
            throw new IllegalArgumentException("AES-256 key must be 32 bytes");
        }
        this.key = Arrays.copyOf(key, key.length);
    }

    public byte[] encrypt(byte[] plaintext) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        byte[] body = transform(Cipher.ENCRYPT_MODE, nonce, plaintext);
        byte[] stored = new byte[nonce.length + body.length];
        System.arraycopy(nonce, 0, stored, 0, nonce.length);
        System.arraycopy(body, 0, stored, nonce.length, body.length);
        return stored;
    }

    public byte[] decrypt(byte[] stored) {
        if (stored.length <= NONCE_BYTES) {
            throw new IllegalArgumentException("Ciphertext is too short");
        }
        byte[] nonce = Arrays.copyOfRange(stored, 0, NONCE_BYTES);
        byte[] body = Arrays.copyOfRange(stored, NONCE_BYTES, stored.length);
        return transform(Cipher.DECRYPT_MODE, nonce, body);
    }

    private byte[] transform(int mode, byte[] nonce, byte[] input) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Secret could not be decrypted", e);
        }
    }
}
