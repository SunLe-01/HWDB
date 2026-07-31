package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record EnterpriseIdentityRevocationRequest(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("external_subject_id") @NotBlank @Size(max = 128) String externalSubjectId,
        @JsonProperty("token_id") @Size(max = 128) String tokenId,
        @JsonProperty("token_expires_at") Instant tokenExpiresAt,
        @JsonProperty("minimum_token_version") @Min(1) Long minimumTokenVersion) {

    public EnterpriseIdentityRevocationRequest {
        boolean tokenRevocation = tokenId != null && !tokenId.isBlank() && tokenExpiresAt != null;
        if (!tokenRevocation && minimumTokenVersion == null) {
            throw new IllegalArgumentException("A token or subject version revocation is required");
        }
        if ((tokenId == null) != (tokenExpiresAt == null)) {
            throw new IllegalArgumentException("Token id and expiration must be supplied together");
        }
    }
}
