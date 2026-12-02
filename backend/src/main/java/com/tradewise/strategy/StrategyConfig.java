package com.tradewise.strategy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class StrategyConfig {

    private StrategyConfig() {
    }

    public static String hash(String json) {
        if (json == null || !json.contains("\"style\"") || !json.contains("\"minScore\"")) {
            throw new IllegalArgumentException("Strategy config must include style and minScore");
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
