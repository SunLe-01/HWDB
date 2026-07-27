package com.huaweidb.config.security;

import java.util.List;
import java.util.Locale;

public final class SecretPolicy {

    private static final List<String> WEAK_MARKERS =
            List.of("123456", "changeme", "password", "replace-with", "secret-reference");

    private SecretPolicy() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static boolean isStrong(SecretValue value, int minimumLength) {
        if (value == null || value.isBlank() || value.length() < minimumLength) {
            return false;
        }

        String normalized = value.reveal().toLowerCase(Locale.ROOT);
        if (WEAK_MARKERS.stream().anyMatch(normalized::contains)) {
            return false;
        }

        return value.reveal().codePoints().distinct().limit(8).count() >= 8;
    }
}
