package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.Serializable;
import java.util.List;
import java.util.Objects;

public record SubjectContext(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("subject_id") @NotBlank @Size(max = 128) String subjectId,
        @JsonProperty("subject_type") @NotNull SubjectType subjectType,
        @JsonProperty("organization_id") @NotBlank @Size(max = 128) String organizationId,
        @NotNull @Size(max = 64) List<@NotBlank @Size(max = 64) String> roles,
        @NotNull @Valid @Size(max = 128) List<SubjectAttribute> attributes,
        @JsonProperty("authorization_version") @Min(1) Long authorizationVersion)
        implements Serializable {

    public SubjectContext {
        roles = List.copyOf(Objects.requireNonNull(roles, "roles"));
        attributes = List.copyOf(Objects.requireNonNull(attributes, "attributes"));
    }

    public SubjectContext(
            String contractVersion,
            String subjectId,
            SubjectType subjectType,
            String organizationId,
            List<String> roles,
            List<SubjectAttribute> attributes) {
        this(contractVersion, subjectId, subjectType, organizationId, roles, attributes, null);
    }

    public enum SubjectType {
        USER,
        SERVICE,
        SYSTEM
    }

    public record SubjectAttribute(
            @NotBlank @Size(max = 64) String name, @NotBlank @Size(max = 256) String value)
            implements Serializable {}
}
