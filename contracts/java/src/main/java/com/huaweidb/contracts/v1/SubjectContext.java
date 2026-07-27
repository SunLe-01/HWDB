package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;

public record SubjectContext(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("subject_id") @NotBlank @Size(max = 128) String subjectId,
        @JsonProperty("subject_type") @NotNull SubjectType subjectType,
        @JsonProperty("organization_id") @NotBlank @Size(max = 128) String organizationId,
        @NotNull @Size(max = 64) List<@NotBlank @Size(max = 64) String> roles,
        @NotNull @Valid @Size(max = 128) List<SubjectAttribute> attributes) {

    public SubjectContext {
        roles = List.copyOf(Objects.requireNonNull(roles, "roles"));
        attributes = List.copyOf(Objects.requireNonNull(attributes, "attributes"));
    }

    public enum SubjectType {
        USER,
        SERVICE,
        SYSTEM
    }

    public record SubjectAttribute(
            @NotBlank @Size(max = 64) String name, @NotBlank @Size(max = 256) String value) {}
}
