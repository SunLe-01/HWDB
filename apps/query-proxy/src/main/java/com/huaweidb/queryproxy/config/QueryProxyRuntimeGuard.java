package com.huaweidb.queryproxy.config;

import java.util.Arrays;
import java.util.Locale;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class QueryProxyRuntimeGuard implements SmartInitializingSingleton {

    private final Environment springEnvironment;
    private final QueryProxyProperties properties;

    public QueryProxyRuntimeGuard(Environment springEnvironment, QueryProxyProperties properties) {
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
                    "Query Proxy environment must match an explicitly active Spring profile");
        }

        String debugSetting = springEnvironment.getProperty("debug", "false");
        if (properties.environment() == QueryProxyProperties.RuntimeEnvironment.STAGING
                && !"false".equalsIgnoreCase(debugSetting)) {
            throw new IllegalStateException("Debug mode is forbidden in staging");
        }
    }
}
