package com.huaweidb.config.security;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Objects;

/** A configuration secret whose normal string and JSON representations are always redacted. */
public final class SecretValue {

    public static final String REDACTED = "[REDACTED]";

    private final String value;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public SecretValue(String value) {
        this.value = Objects.requireNonNull(value, "Secret value is required");
    }

    @JsonIgnore
    public String reveal() {
        return value;
    }

    public boolean isBlank() {
        return value.isBlank();
    }

    public int length() {
        return value.length();
    }

    @JsonValue
    public String redacted() {
        return REDACTED;
    }

    @Override
    public String toString() {
        return REDACTED;
    }
}
