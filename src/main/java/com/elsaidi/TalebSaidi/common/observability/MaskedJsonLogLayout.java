package com.elsaidi.TalebSaidi.common.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.LayoutBase;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;

/**
 * Zero-dependency structured NDJSON Logback layout for Staging & Production (OPS-007, final.pdf p. 116).
 * Emits one JSON object per line containing UTC timestamp, level, service, correlationId, HTTP context,
 * logger, thread, masked message, and bounded sanitized stack trace.
 */
public class MaskedJsonLogLayout extends LayoutBase<ILoggingEvent> {

    private String serviceName = "taleb-saidi-lms";

    public void setServiceName(String serviceName) {
        if (serviceName != null && !serviceName.isBlank()) {
            this.serviceName = serviceName.trim();
        }
    }

    @Override
    public String doLayout(ILoggingEvent event) {
        if (event == null) {
            return "";
        }
        Map<String, String> mdc = event.getMDCPropertyMap();
        String correlationId = mdc != null ? mdc.getOrDefault("correlationId", mdc.get("cid")) : null;
        String httpMethod = mdc != null ? mdc.get("httpMethod") : null;
        String httpPath = mdc != null ? mdc.get("httpPath") : null;

        String maskedMessage = SensitiveLogMasker.mask(event.getFormattedMessage());

        StringBuilder json = new StringBuilder(384);
        json.append('{');
        appendField(json, "timestamp", Instant.ofEpochMilli(event.getTimeStamp()).toString(), true);
        appendField(json, "level", event.getLevel() != null ? event.getLevel().toString() : "INFO", false);
        appendField(json, "service", serviceName, false);
        appendField(json, "correlationId", correlationId != null ? correlationId : "none", false);
        if (httpMethod != null) {
            appendField(json, "httpMethod", httpMethod, false);
        }
        if (httpPath != null) {
            appendField(json, "httpPath", SensitiveLogMasker.mask(httpPath), false);
        }
        appendField(json, "thread", event.getThreadName(), false);
        appendField(json, "logger", event.getLoggerName(), false);
        appendField(json, "message", maskedMessage != null ? maskedMessage : "", false);

        IThrowableProxy tp = event.getThrowableProxy();
        if (tp != null) {
            appendField(json, "exceptionClass", tp.getClassName(), false);
            String rawTrace = ThrowableProxyUtil.asString(tp);
            String sanitizedTrace = SensitiveLogMasker.mask(rawTrace);
            if (sanitizedTrace.length() > 8192) {
                sanitizedTrace = sanitizedTrace.substring(0, 8192) + "...[truncated]";
            }
            appendField(json, "stackTrace", sanitizedTrace, false);
        }
        json.append("}\n");
        return json.toString();
    }

    private static void appendField(StringBuilder sb, String key, String value, boolean first) {
        if (!first) {
            sb.append(',');
        }
        sb.append('"').append(escapeJson(key)).append("\":\"").append(escapeJson(value)).append('"');
    }

    static String escapeJson(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
