package com.tradewise.security.crypto;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Encrypted values in {@code ops.secret}. Plaintext exists only in memory, and never in SQL parameters twice. */
@Component
public class SecretStore {

    static final String KEY_ID = "local-1";

    private final JdbcClient jdbc;
    private final MasterKey masterKey;

    public SecretStore(JdbcClient jdbc, MasterKey masterKey) {
        this.jdbc = jdbc;
        this.masterKey = masterKey;
    }

    public void put(String name, String plaintext) {
        byte[] stored = box().encrypt(plaintext.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        jdbc.sql("""
                INSERT INTO ops.secret (name, ciphertext, key_id) VALUES (:name, :ciphertext, :keyId)
                ON CONFLICT (name) DO UPDATE
                    SET ciphertext = EXCLUDED.ciphertext, key_id = EXCLUDED.key_id, updated_at = now()""")
                .param("name", name)
                .param("ciphertext", stored)
                .param("keyId", KEY_ID)
                .update();
    }

    public Optional<String> get(String name) {
        return jdbc.sql("SELECT ciphertext FROM ops.secret WHERE name = :name")
                .param("name", name)
                .query(byte[].class)
                .optional()
                .map(stored -> new String(box().decrypt(stored), java.nio.charset.StandardCharsets.UTF_8));
    }

    private SecretBox box() {
        return new SecretBox(masterKey.bytes());
    }
}
