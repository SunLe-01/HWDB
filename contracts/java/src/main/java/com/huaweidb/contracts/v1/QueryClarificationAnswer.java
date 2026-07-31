package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;

public record QueryClarificationAnswer(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("idempotency_key")
                @NotBlank
                @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{7,127}$")
                String idempotencyKey,
        @NotNull @Valid @Size(min = 1, max = 8) List<Answer> answers) {

    public QueryClarificationAnswer {
        answers = List.copyOf(Objects.requireNonNull(answers, "answers"));
    }

    public record Answer(
            @JsonProperty("question_id") @NotBlank @Size(max = 128) String questionId,
            @NotBlank @Size(max = 500) String value) {}
}
