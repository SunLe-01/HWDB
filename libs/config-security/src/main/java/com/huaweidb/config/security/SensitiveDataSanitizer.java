package com.huaweidb.config.security;

import java.util.regex.Pattern;

public final class SensitiveDataSanitizer {

    private static final String MASK = "[REDACTED]";
    private static final Pattern SENSITIVE_PAIR =
            Pattern.compile(
                    "(?i)([a-z0-9_.-]*(?:authorization|proxy-authorization|cookie|set-cookie|"
                            + "x-api-key|api[_-]?key|password|passwd|secret|token|jwt|"
                            + "signing[_-]?key)[a-z0-9_.-]*)\\s*([:=])\\s*"
                            + "(\\\"[^\\\"]*\\\"|'[^']*'|[^\\s,;]+)");
    private static final Pattern BEARER = Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern OPENAI_STYLE_KEY = Pattern.compile("\\bsk-[A-Za-z0-9_-]{12,}\\b");
    private static final Pattern URI_USER_INFO =
            Pattern.compile("(?i)([a-z][a-z0-9+.-]*://)[^/@\\s]+:[^/@\\s]+@");
    private static final Pattern JDBC_PASSWORD =
            Pattern.compile("(?i)(jdbc:[^\\s]*[?&](?:password|pwd)=)[^&\\s]+");
    private static final Pattern EMAIL =
            Pattern.compile("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b");
    private static final Pattern MOBILE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");

    private SensitiveDataSanitizer() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static String sanitize(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }

        String sanitized = BEARER.matcher(input).replaceAll("Bearer " + MASK);
        sanitized = SENSITIVE_PAIR.matcher(sanitized).replaceAll("$1$2" + MASK);
        sanitized = OPENAI_STYLE_KEY.matcher(sanitized).replaceAll(MASK);
        sanitized = URI_USER_INFO.matcher(sanitized).replaceAll("$1" + MASK + "@");
        sanitized = JDBC_PASSWORD.matcher(sanitized).replaceAll("$1" + MASK);
        sanitized = EMAIL.matcher(sanitized).replaceAll(MASK);
        return MOBILE.matcher(sanitized).replaceAll(MASK);
    }
}
