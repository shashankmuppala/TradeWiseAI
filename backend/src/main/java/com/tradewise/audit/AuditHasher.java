package com.tradewise.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Component
class AuditHasher {

    static final String GENESIS_HASH = "0".repeat(64);

    private static final TypeReference<TreeMap<String, String>> DETAILS_TYPE = new TypeReference<>() {
    };

    private final JsonMapper jsonMapper;

    AuditHasher(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    String canonicalDetails(Map<String, String> details) {
        return jsonMapper.writeValueAsString(new TreeMap<>(details));
    }

    String canonicalDetailsFromStoredJson(String storedJson) {
        return canonicalDetails(jsonMapper.readValue(storedJson, DETAILS_TYPE));
    }

    String hash(String prevHash, Instant occurredAt, AuditActor actor, String actorName, String eventType,
            String entityType, String entityId, String canonicalDetails) {
        String material = String.join("\n",
                prevHash,
                occurredAt.toString(),
                actor.name(),
                nullToEmpty(actorName),
                eventType,
                nullToEmpty(entityType),
                nullToEmpty(entityId),
                canonicalDetails);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
