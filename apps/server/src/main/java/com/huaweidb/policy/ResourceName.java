package com.huaweidb.policy;

import java.util.Objects;
import java.util.regex.Pattern;

public record ResourceName(String value) {

    private static final Pattern VALID_NAME =
            Pattern.compile("^(domain|metric|dimension|table|column):[a-z][a-z0-9_.-]{0,126}$");

    public ResourceName {
        Objects.requireNonNull(value, "value");
        if (!VALID_NAME.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid policy resource name");
        }
    }

    public String type() {
        return value.substring(0, value.indexOf(':'));
    }

    public String identifier() {
        return value.substring(value.indexOf(':') + 1);
    }
}
