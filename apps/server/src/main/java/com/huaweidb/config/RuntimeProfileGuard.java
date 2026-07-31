package com.huaweidb.config;

import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class RuntimeProfileGuard implements SmartInitializingSingleton {

    private final Environment springEnvironment;
    private final HuaweiDbProperties properties;

    public RuntimeProfileGuard(Environment springEnvironment, HuaweiDbProperties properties) {
        this.springEnvironment = springEnvironment;
        this.properties = properties;
    }

    @Override
    public void afterSingletonsInstantiated() {
        String expectedProfile = properties.environment().name().toLowerCase(Locale.ROOT);
        boolean profileMatches =
                Arrays.stream(springEnvironment.getActiveProfiles())
                        .anyMatch(expectedProfile::equalsIgnoreCase);
        if (!profileMatches) {
            throw new IllegalStateException(
                    "Runtime environment must match an explicitly active Spring profile");
        }

        String debugSetting = springEnvironment.getProperty("debug", "false");
        if (properties.environment() == HuaweiDbProperties.RuntimeEnvironment.STAGING
                && !"false".equalsIgnoreCase(debugSetting)) {
            throw new IllegalStateException("Debug mode is forbidden in staging");
        }
        if (properties.identity().providerMode() == HuaweiDbProperties.IdentityProviderMode.DUAL
                && !properties.identity().acceptsLocalTokens(Instant.now())) {
            throw new IllegalStateException(
                    "The configured dual identity migration window expired");
        }
    }
}
