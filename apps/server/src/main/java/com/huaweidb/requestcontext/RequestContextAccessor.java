package com.huaweidb.requestcontext;

import com.huaweidb.contracts.v1.RequestContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.Optional;
import org.slf4j.MDC;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Role;
import org.springframework.stereotype.Component;

@Component
@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
public final class RequestContextAccessor {

    private static final ContextKey<RequestContext> OTEL_CONTEXT_KEY =
            ContextKey.named("huaweidb-request-context");
    private static final ThreadLocal<RequestContext> CURRENT = new ThreadLocal<>();

    public Optional<RequestContext> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public Optional<RequestContext> currentOpenTelemetryContext() {
        return Optional.ofNullable(Context.current().get(OTEL_CONTEXT_KEY));
    }

    public RequestContext requireCurrent() {
        return current()
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "No RequestContext is bound to this thread"));
    }

    public Scope bind(RequestContext requestContext) {
        RequestContext previous = CURRENT.get();
        String previousRequestId = MDC.get("request_id");
        String previousTraceId = MDC.get("trace_id");
        Scope openTelemetryScope =
                Context.current().with(OTEL_CONTEXT_KEY, requestContext).makeCurrent();

        CURRENT.set(requestContext);
        MDC.put("request_id", requestContext.requestId());
        MDC.put("trace_id", requestContext.traceId());

        return () -> {
            try {
                openTelemetryScope.close();
            } finally {
                restoreCurrent(previous);
                restoreMdc("request_id", previousRequestId);
                restoreMdc("trace_id", previousTraceId);
            }
        };
    }

    private static void restoreCurrent(RequestContext previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }

    private static void restoreMdc(String key, String previous) {
        if (previous == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, previous);
        }
    }
}
