package com.elsaidi.TalebSaidi.identity.infrastructure.sms;

import com.elsaidi.TalebSaidi.identity.application.SmsProvider;
import com.elsaidi.TalebSaidi.identity.application.SmsSendResult;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Mock SMS provider for local development, CI, and test execution (ID-004, D-004).
 * <p>
 * Simulates SMS dispatch with zero external provider cost or reliance on external network.
 * In dev/test profiles, retains an in-memory audit log of dispatched codes to allow automated
 * verification tests to inspect the dispatched code without exposing it in persistent storage.
 */
@Slf4j
@Component("mockSmsProvider")
public class MockLoggingSmsProvider implements SmsProvider {

    public static final String PROVIDER_NAME = "mock";

    public record DispatchedMessage(
            String normalizedPhone,
            String plainCode,
            OtpPurpose purpose,
            Instant timestamp
    ) {
    }

    private final Map<String, List<DispatchedMessage>> historyByPhone = new ConcurrentHashMap<>();
    private final Map<String, Boolean> failureSimulations = new ConcurrentHashMap<>();
    private volatile boolean globalSimulateFailure = false;

    @Override
    public String getProviderName() {
        return PROVIDER_NAME;
    }

    @Override
    public SmsSendResult sendOtp(String normalizedPhone, String plainCode, OtpPurpose purpose) {
        String cleanPhone = PhoneNormalizer.normalize(normalizedPhone);
        String masked = PhoneNormalizer.maskSafe(cleanPhone);

        if (globalSimulateFailure || Boolean.TRUE.equals(failureSimulations.get(cleanPhone))) {
            log.warn("[SMS_MOCK] Simulated provider failure: provider={} phone={} purpose={} status=SIMULATED_FAILURE",
                    PROVIDER_NAME, masked, purpose);
            return SmsSendResult.failure(
                    PROVIDER_NAME,
                    cleanPhone,
                    "SIMULATED_FAILURE",
                    "Simulated SMS gateway network outage"
            );
        }

        DispatchedMessage msg = new DispatchedMessage(cleanPhone, plainCode, purpose, Instant.now());
        historyByPhone.computeIfAbsent(cleanPhone, k -> new CopyOnWriteArrayList<>()).add(msg);

        String mockMsgId = "mock-" + UUID.randomUUID();
        log.info("[SMS_MOCK] Dispatched OTP SMS: provider={} id={} phone={} purpose={} status=DELIVERED",
                PROVIDER_NAME, mockMsgId, masked, purpose);

        return SmsSendResult.success(PROVIDER_NAME, mockMsgId, cleanPhone);
    }

    /**
     * Inspects the latest plain OTP code sent to the given phone number (test helper).
     */
    public Optional<String> getLatestCode(String rawOrNormalizedPhone) {
        if (!PhoneNormalizer.isValid(rawOrNormalizedPhone)) {
            return Optional.empty();
        }
        String clean = PhoneNormalizer.normalize(rawOrNormalizedPhone);
        List<DispatchedMessage> list = historyByPhone.get(clean);
        if (list == null || list.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(list.get(list.size() - 1).plainCode());
    }

    /**
     * Returns total dispatch count for a phone (test helper).
     */
    public int getDispatchCount(String rawOrNormalizedPhone) {
        if (!PhoneNormalizer.isValid(rawOrNormalizedPhone)) {
            return 0;
        }
        String clean = PhoneNormalizer.normalize(rawOrNormalizedPhone);
        List<DispatchedMessage> list = historyByPhone.get(clean);
        return list != null ? list.size() : 0;
    }

    /**
     * Simulates global failure for all dispatches.
     */
    public void setGlobalSimulateFailure(boolean simulate) {
        this.globalSimulateFailure = simulate;
    }

    /**
     * Simulates failure for a specific phone number.
     */
    public void setSimulateFailureForPhone(String rawOrNormalizedPhone, boolean simulate) {
        String clean = PhoneNormalizer.normalize(rawOrNormalizedPhone);
        if (simulate) {
            failureSimulations.put(clean, true);
        } else {
            failureSimulations.remove(clean);
        }
    }

    /**
     * Clears all simulated history and failure states.
     */
    public void clear() {
        historyByPhone.clear();
        failureSimulations.clear();
        globalSimulateFailure = false;
    }
}
