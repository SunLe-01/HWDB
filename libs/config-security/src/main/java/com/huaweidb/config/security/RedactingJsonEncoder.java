package com.huaweidb.config.security;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.encoder.EncoderBase;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;

/** Emits one JSON object per event and only copies explicitly approved MDC fields. */
public final class RedactingJsonEncoder extends EncoderBase<ILoggingEvent> {

    private static final byte[] LINE_SEPARATOR =
            System.lineSeparator().getBytes(StandardCharsets.UTF_8);
    private static final String[] SAFE_MDC_KEYS = {"request_id", "trace_id", "subject_id"};

    private final ObjectMapper objectMapper = new ObjectMapper();
    private String service = "huaweidb";

    public void setService(String service) {
        this.service = service;
    }

    @Override
    public byte[] headerBytes() {
        return null;
    }

    @Override
    public byte[] encode(ILoggingEvent event) {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("timestamp", Instant.ofEpochMilli(event.getTimeStamp()).toString());
        document.put("level", event.getLevel().toString());
        document.put("service", service);
        document.put("logger", event.getLoggerName());
        document.put("thread", event.getThreadName());
        document.put("message", SensitiveDataSanitizer.sanitize(event.getFormattedMessage()));

        Map<String, String> mdc = event.getMDCPropertyMap();
        for (String key : SAFE_MDC_KEYS) {
            String value = mdc.get(key);
            if (value != null && !value.isBlank()) {
                document.put(key, SensitiveDataSanitizer.sanitize(value));
            }
        }

        if (event.getThrowableProxy() != null) {
            String stackTrace = ThrowableProxyUtil.asString(event.getThrowableProxy());
            document.put("exception", SensitiveDataSanitizer.sanitize(stackTrace));
        }

        byte[] json = objectMapper.writeValueAsBytes(document);
        byte[] encoded = new byte[json.length + LINE_SEPARATOR.length];
        System.arraycopy(json, 0, encoded, 0, json.length);
        System.arraycopy(LINE_SEPARATOR, 0, encoded, json.length, LINE_SEPARATOR.length);
        return encoded;
    }

    @Override
    public byte[] footerBytes() {
        return null;
    }
}
