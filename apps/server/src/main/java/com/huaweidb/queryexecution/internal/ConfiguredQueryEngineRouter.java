package com.huaweidb.queryexecution.internal;

import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.queryexecution.QueryEngineRouter;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
final class ConfiguredQueryEngineRouter implements QueryEngineRouter {

    private final HuaweiDbProperties.QueryProxySettings settings;

    ConfiguredQueryEngineRouter(HuaweiDbProperties properties) {
        settings = properties.queryProxy();
    }

    @Override
    public String route(String domainId, SubjectContext subject) {
        Objects.requireNonNull(domainId, "domainId");
        Objects.requireNonNull(subject, "subject");
        return settings.engineFor(domainId);
    }
}
