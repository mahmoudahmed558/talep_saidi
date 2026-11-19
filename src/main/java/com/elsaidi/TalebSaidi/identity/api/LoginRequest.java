package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request DTO for user authentication via Egyptian mobile phone, password, and optional device metadata (ID-006, ID-010).
 */
public record LoginRequest(
        @EgyptianPhone
        String phone,

        @NotBlank(message = "كلمة المرور مطلوبة")
        String password,

        @Size(max = 256, message = "معرّف الجهاز طويل جداً")
        String deviceFingerprint,

        @Size(max = 100, message = "اسم الجهاز طويل جداً")
        String deviceLabel
) {
    public LoginRequest(String phone, String password) {
        this(phone, password, null, null);
    }

    public LoginRequest withFallbackDevice(String headerFingerprint, String headerLabel) {
        String fp = (deviceFingerprint != null && !deviceFingerprint.isBlank()) ? deviceFingerprint : headerFingerprint;
        String lbl = (deviceLabel != null && !deviceLabel.isBlank()) ? deviceLabel : headerLabel;
        return new LoginRequest(phone, password, fp, lbl);
    }

    @Override
    public String toString() {
        return "LoginRequest{" +
                "phone='" + PhoneNormalizer.maskSafe(phone) + '\'' +
                ", password='********'" +
                ", hasDeviceFingerprint=" + (deviceFingerprint != null && !deviceFingerprint.isBlank()) +
                ", deviceLabel='" + deviceLabel + '\'' +
                '}';
    }
}
