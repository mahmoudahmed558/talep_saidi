package com.elsaidi.TalebSaidi.identity.domain;

import lombok.Getter;

import java.util.Optional;

/**
 * Valid mobile network operators (MNOs) in Egypt operating under the National
 * Telecommunications Regulatory Authority (NTRA) numbering plan.
 * Each carrier possesses a dedicated 3-digit national prefix (01x) and 4-digit E.164 prefix (+201x).
 */
@Getter
public enum EgyptianCarrier {
    VODAFONE("010", "+2010", "Vodafone Egypt"),
    ETISALAT("011", "+2011", "Etisalat Misr (e&)"),
    ORANGE("012", "+2012", "Orange Egypt"),
    WE("015", "+2015", "WE (Telecom Egypt)");

    private final String nationalPrefix;
    private final String internationalPrefix;
    private final String displayName;

    EgyptianCarrier(String nationalPrefix, String internationalPrefix, String displayName) {
        this.nationalPrefix = nationalPrefix;
        this.internationalPrefix = internationalPrefix;
        this.displayName = displayName;
    }

    /**
     * Resolves the carrier from either a national prefix (e.g., "010") or an international prefix (e.g., "+2010").
     */
    public static Optional<EgyptianCarrier> fromPrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return Optional.empty();
        }
        for (EgyptianCarrier carrier : values()) {
            if (carrier.nationalPrefix.equals(prefix) || carrier.internationalPrefix.equals(prefix)) {
                return Optional.of(carrier);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves the carrier from a normalized 13-character E.164 Egyptian mobile number (e.g. "+201012345678").
     */
    public static Optional<EgyptianCarrier> fromNormalizedE164(String e164Phone) {
        if (e164Phone == null || e164Phone.length() < 5 || !e164Phone.startsWith("+201")) {
            return Optional.empty();
        }
        String prefix = e164Phone.substring(0, 5); // "+2010", "+2011", "+2012", "+2015"
        for (EgyptianCarrier carrier : values()) {
            if (carrier.internationalPrefix.equals(prefix)) {
                return Optional.of(carrier);
            }
        }
        return Optional.empty();
    }
}
