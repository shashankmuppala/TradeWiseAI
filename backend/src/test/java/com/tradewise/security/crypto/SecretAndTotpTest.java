package com.tradewise.security.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class SecretAndTotpTest {

    @Test
    void roundTripsAndRejectsTampering() {
        SecretBox box = new SecretBox(new byte[32]);
        byte[] stored = box.encrypt("pin-value".getBytes(StandardCharsets.UTF_8));

        assertThat(new String(box.decrypt(stored), StandardCharsets.UTF_8)).isEqualTo("pin-value");
        assertThat(new String(stored, StandardCharsets.UTF_8)).doesNotContain("pin-value");

        byte[] tampered = Arrays.copyOf(stored, stored.length);
        tampered[tampered.length - 1] ^= 0x01;
        assertThatThrownBy(() -> box.decrypt(tampered)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void matchesTheRfc6238Vectors() {
        byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        assertThat(Totp.code(secret, Instant.ofEpochSecond(59))).isEqualTo("287082");
        assertThat(Totp.code(secret, Instant.ofEpochSecond(1111111109))).isEqualTo("081804");
    }

    @Test
    void decodesAnAuthenticatorSecret() {
        assertThat(Totp.decodeBase32("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"))
                .isEqualTo("12345678901234567890".getBytes(StandardCharsets.US_ASCII));
    }
}
