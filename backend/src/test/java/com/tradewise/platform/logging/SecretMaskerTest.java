package com.tradewise.platform.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SecretMaskerTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "login password=hunter2secret ok              | login password=**** ok",
        "{\"apiKey\":\"abcd1234\",\"x\":1}            | {\"apiKey\":\"****\",\"x\":1}",
        "Authorization: Bearer abc.def-ghi            | Authorization: Bearer ****",
        "token=eyJhbGciOiJIUzUxMiJ9.eyJzdWIiOiIx.sig  | token=****",
        "jwtToken: eyJhbGciOiJIUzUxMiJ9.eyJzdWIiOiIx. | jwtToken: ****",
        "totp=123456&pin=4321                         | totp=****&pin=****",
        "refresh_token=zzz feedToken=yyy              | refresh_token=**** feedToken=****"
    })
    void masksCredentials(String input, String expected) {
        assertThat(SecretMasker.mask(input)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Loaded 50 instruments for NSE",
        "Spinning up backfill for RELIANCE",
        "Tokenizer finished"
    })
    void leavesOrdinaryTextAlone(String input) {
        assertThat(SecretMasker.mask(input)).isEqualTo(input);
    }
}
