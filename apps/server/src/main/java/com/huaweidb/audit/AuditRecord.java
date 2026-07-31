package com.huaweidb.audit;

import com.huaweidb.contracts.v1.AuditEvent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

public record AuditRecord(
        @NotNull AuditEvent.EventType eventType,
        @Size(max = 128) String actorId,
        @NotNull AuditEvent.Outcome outcome,
        @NotBlank @Size(max = 64) String resourceType,
        @NotBlank @Size(max = 128) String resourceId,
        @NotNull @Valid @Size(max = 128) List<AuditEvent.AuditAttribute> attributes) {

    private static final Pattern ATTRIBUTE_NAME = Pattern.compile("^[a-z][a-z0-9_]{0,63}$");
    private static final Set<String> FORBIDDEN_ATTRIBUTE_NAMES =
            Set.of(
                    "sql",
                    "prompt",
                    "password",
                    "secret",
                    "api_key",
                    "access_token",
                    "refresh_token",
                    "credential",
                    "cookie",
                    "authorization");

    public AuditRecord {
        attributes = List.copyOf(Objects.requireNonNull(attributes, "attributes"));
        HashSet<String> names = new HashSet<>();
        for (AuditEvent.AuditAttribute attribute : attributes) {
            if (!ATTRIBUTE_NAME.matcher(attribute.name()).matches()
                    || FORBIDDEN_ATTRIBUTE_NAMES.contains(attribute.name())
                    || containsControlCharacter(attribute.value())) {
                throw new IllegalArgumentException("Unsafe audit attribute");
            }
            if (!names.add(attribute.name())) {
                throw new IllegalArgumentException("Audit attribute names must be unique");
            }
        }
    }

    private static boolean containsControlCharacter(String value) {
        return value.chars().anyMatch(character -> Character.isISOControl(character));
    }
}
