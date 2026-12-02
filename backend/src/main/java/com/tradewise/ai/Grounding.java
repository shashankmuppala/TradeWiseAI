package com.tradewise.ai;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rejects an explanation that mentions a price the snapshot does not contain. */
public final class Grounding {

    private static final Pattern PRICE = Pattern.compile("\\d+\\.\\d+|\\d{4,}");

    private Grounding() {
    }

    public static void requirePricesIn(String text, List<BigDecimal> allowed) {
        Matcher matcher = PRICE.matcher(text);
        while (matcher.find()) {
            BigDecimal mentioned = new BigDecimal(matcher.group());
            boolean known = allowed.stream().anyMatch(price -> price.compareTo(mentioned) == 0);
            if (!known) {
                throw new GroundingException("price " + matcher.group() + " is not in the snapshot");
            }
        }
    }

    public static final class GroundingException extends RuntimeException {
        public GroundingException(String message) {
            super(message);
        }
    }
}
