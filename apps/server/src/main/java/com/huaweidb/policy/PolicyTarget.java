package com.huaweidb.policy;

import java.util.Objects;

public record PolicyTarget(PolicyAction action, ResourceName resource) {

    public PolicyTarget {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(resource, "resource");
    }
}
