package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record TokenResponse(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("token_type") @NotNull TokenType tokenType,
        @JsonProperty("access_token") @NotBlank @Size(max = 8192) String accessToken,
        @JsonProperty("expires_in") @Min(1) long expiresIn,
        @JsonProperty("refresh_token") @NotBlank @Size(max = 512) String refreshToken,
        @JsonProperty("refresh_expires_in") @Min(1) long refreshExpiresIn) {

    public enum TokenType {
        Bearer
    }

    @Override
    public String toString() {
        return "TokenResponse[tokenType=Bearer, tokens=[REDACTED]]";
    }
}
