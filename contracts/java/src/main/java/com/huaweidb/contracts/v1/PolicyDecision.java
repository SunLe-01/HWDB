package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;

public record PolicyDecision(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("decision_id") @NotBlank @Size(max = 128) String decisionId,
        @NotNull Effect effect,
        @JsonProperty("subject_id") @NotBlank @Size(max = 128) String subjectId,
        @JsonProperty("policy_version") @NotBlank @Size(max = 64) String policyVersion,
        @JsonProperty("reason_codes") @NotNull @Size(max = 32)
                List<@NotBlank @Size(max = 64) String> reasonCodes,
        @NotNull @Valid @Size(max = 128) List<PolicyObligation> obligations,
        @JsonProperty("data_constraints") @Valid DataConstraints dataConstraints) {

    public PolicyDecision {
        reasonCodes = List.copyOf(Objects.requireNonNull(reasonCodes, "reasonCodes"));
        obligations = List.copyOf(Objects.requireNonNull(obligations, "obligations"));
    }

    public PolicyDecision(
            String contractVersion,
            String decisionId,
            Effect effect,
            String subjectId,
            String policyVersion,
            List<String> reasonCodes,
            List<PolicyObligation> obligations) {
        this(
                contractVersion,
                decisionId,
                effect,
                subjectId,
                policyVersion,
                reasonCodes,
                obligations,
                null);
    }

    public enum Effect {
        ALLOW,
        DENY
    }

    public enum ObligationType {
        ROW_FILTER,
        COLUMN_MASK,
        MAX_ROWS,
        AUDIT_REQUIRED
    }

    public record PolicyObligation(
            @NotNull ObligationType type,
            @JsonProperty("resource_id") @NotBlank @Size(max = 128) String resourceId,
            @Size(max = 512) String value) {}

    public record DataConstraints(
            @JsonProperty("allowed_domains") @NotNull @Size(max = 128)
                    List<@NotBlank @Size(max = 128) String> allowedDomains,
            @JsonProperty("visible_assets") @NotNull @Size(max = 512)
                    List<@NotBlank @Size(max = 128) String> visibleAssets,
            @JsonProperty("row_filters") @NotNull @Valid @Size(max = 128)
                    List<RowFilter> rowFilters,
            @JsonProperty("column_masks") @NotNull @Valid @Size(max = 128)
                    List<ColumnMask> columnMasks,
            @JsonProperty("max_rows") @NotNull @Min(1) Long maxRows,
            @JsonProperty("max_cost") @NotNull @Min(1) Long maxCost,
            @JsonProperty("export_allowed") boolean exportAllowed,
            @JsonProperty("share_allowed") boolean shareAllowed) {

        public DataConstraints {
            allowedDomains = List.copyOf(Objects.requireNonNull(allowedDomains, "allowedDomains"));
            visibleAssets = List.copyOf(Objects.requireNonNull(visibleAssets, "visibleAssets"));
            rowFilters = List.copyOf(Objects.requireNonNull(rowFilters, "rowFilters"));
            columnMasks = List.copyOf(Objects.requireNonNull(columnMasks, "columnMasks"));
        }
    }

    public record RowFilter(
            @JsonProperty("field_id") @NotBlank @Size(max = 128) String fieldId,
            @NotNull FilterOperator operator,
            @NotNull @Size(min = 1, max = 100) List<@NotBlank @Size(max = 256) String> values) {

        public RowFilter {
            values = List.copyOf(Objects.requireNonNull(values, "values"));
        }
    }

    public record ColumnMask(
            @JsonProperty("field_id") @NotBlank @Size(max = 128) String fieldId,
            @JsonProperty("mask_type") @NotNull MaskType maskType) {}

    public enum FilterOperator {
        EQ,
        IN
    }

    public enum MaskType {
        LAST4,
        HASH,
        REDACT
    }
}
