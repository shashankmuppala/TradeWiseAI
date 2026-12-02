package com.tradewise.platform.logging;

import java.util.regex.Pattern;

/** Redacts credentials from log text. Applied to every log message and stack trace. */
public final class SecretMasker {

    static final String MASK = "****";

    private static final Pattern KEY_VALUE = Pattern.compile(
            "(?i)\\b(password|passwd|pwd|secret|client[_-]?secret|token|access[_-]?token|refresh[_-]?token"
                    + "|jwt[_-]?token|feed[_-]?token|api[_-]?key|apikey|x-privatekey|totp|pin|authorization)\\b"
                    + "(\"?\\s*[:=]\\s*\"?)(?!\\*{4}|bearer\\b)([^\\s,;&\"'}]+)");

    private static final Pattern BEARER = Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9\\-._~+/]+=*");

    private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*");

    private SecretMasker() {
    }

    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String masked = BEARER.matcher(text).replaceAll("$1" + MASK);
        masked = JWT.matcher(masked).replaceAll(MASK);
        return KEY_VALUE.matcher(masked).replaceAll("$1$2" + MASK);
    }
}
