package com.huaweidb.requestcontext;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.RequestContext;
import io.opentelemetry.context.Scope;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.filter.OncePerRequestFilter;

public final class RequestContextWebFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID_HEADER = "X-Request-ID";
    public static final String TRACE_ID_HEADER = "X-Trace-ID";

    private static final String REQUEST_CONTEXT_ATTRIBUTE =
            RequestContextWebFilter.class.getName() + ".context";
    private static final Pattern SAFE_IDENTIFIER =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");
    private static final Pattern TRACE_PARENT =
            Pattern.compile("^[0-9a-f]{2}-([0-9a-f]{32})-[0-9a-f]{16}-[0-9a-f]{2}$");
    private static final String ZERO_TRACE_ID = "00000000000000000000000000000000";

    private final RequestContextAccessor requestContextAccessor;
    private final Clock clock;
    private final SecureRandom secureRandom;

    public RequestContextWebFilter(RequestContextAccessor requestContextAccessor) {
        this(requestContextAccessor, Clock.systemUTC(), new SecureRandom());
    }

    RequestContextWebFilter(
            RequestContextAccessor requestContextAccessor, Clock clock, SecureRandom secureRandom) {
        this.requestContextAccessor = requestContextAccessor;
        this.clock = clock;
        this.secureRandom = secureRandom;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        RequestContext requestContext = contextFor(request);
        response.setHeader(REQUEST_ID_HEADER, requestContext.requestId());
        response.setHeader(TRACE_ID_HEADER, requestContext.traceId());

        try (Scope ignored = requestContextAccessor.bind(requestContext)) {
            filterChain.doFilter(request, response);
        }
    }

    private RequestContext contextFor(HttpServletRequest request) {
        Object existing = request.getAttribute(REQUEST_CONTEXT_ATTRIBUTE);
        if (existing instanceof RequestContext requestContext) {
            return requestContext;
        }

        RequestContext requestContext =
                new RequestContext(
                        ContractVersions.V1,
                        requestId(request),
                        traceId(request),
                        RequestContext.Caller.ANONYMOUS_HTTP,
                        locale(request),
                        Instant.now(clock),
                        safeIdentifierOrNull(request.getRequestedSessionId()));
        request.setAttribute(REQUEST_CONTEXT_ATTRIBUTE, requestContext);
        return requestContext;
    }

    private static String requestId(HttpServletRequest request) {
        Enumeration<String> suppliedValues = request.getHeaders(REQUEST_ID_HEADER);
        if (suppliedValues != null && suppliedValues.hasMoreElements()) {
            String supplied = suppliedValues.nextElement();
            if (!suppliedValues.hasMoreElements() && isSafeIdentifier(supplied)) {
                return supplied;
            }
        }
        return UUID.randomUUID().toString();
    }

    private String traceId(HttpServletRequest request) {
        String traceParent = request.getHeader("traceparent");
        if (traceParent != null) {
            Matcher matcher = TRACE_PARENT.matcher(traceParent);
            if (matcher.matches() && !ZERO_TRACE_ID.equals(matcher.group(1))) {
                return matcher.group(1);
            }
        }

        byte[] bytes = new byte[16];
        do {
            secureRandom.nextBytes(bytes);
        } while (allZero(bytes));
        return HexFormat.of().formatHex(bytes);
    }

    private static String locale(HttpServletRequest request) {
        Locale requestLocale = request.getLocale();
        String languageTag = requestLocale == null ? "und" : requestLocale.toLanguageTag();
        return languageTag.length() <= 35 ? languageTag : "und";
    }

    private static String safeIdentifierOrNull(String value) {
        return isSafeIdentifier(value) ? value : null;
    }

    private static boolean isSafeIdentifier(String value) {
        return value != null && SAFE_IDENTIFIER.matcher(value).matches();
    }

    private static boolean allZero(byte[] bytes) {
        for (byte value : bytes) {
            if (value != 0) {
                return false;
            }
        }
        return true;
    }
}
