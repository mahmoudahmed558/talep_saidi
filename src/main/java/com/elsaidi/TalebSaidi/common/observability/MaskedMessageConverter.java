package com.elsaidi.TalebSaidi.common.observability;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * Logback pattern converter ({@code %maskedMsg}) ensuring local/test console logs
 * never print raw passwords, JWTs, OTPs, activation codes, or unmasked Egyptian phone numbers (OPS-007).
 */
public class MaskedMessageConverter extends ClassicConverter {

    @Override
    public String convert(ILoggingEvent event) {
        if (event == null) {
            return "";
        }
        return SensitiveLogMasker.mask(event.getFormattedMessage());
    }
}
