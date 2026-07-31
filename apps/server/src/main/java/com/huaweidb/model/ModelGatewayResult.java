package com.huaweidb.model;

import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.QueryIrGenerationResult;
import java.util.Objects;

public record ModelGatewayResult(
        QueryIr candidate,
        String provider,
        String model,
        String promptVersion,
        QueryIrGenerationResult.ModelUsage usage) {

    public ModelGatewayResult {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(promptVersion, "promptVersion");
        Objects.requireNonNull(usage, "usage");
    }
}
