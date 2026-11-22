package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.security.StudentWatermarkProfile;
import com.elsaidi.TalebSaidi.common.security.StudentWatermarkProfileProvider;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Identity module provider implementation for dynamic viewing watermark profile resolution (MED-007).
 * Extracts student full name and masked phone number (e.g. {@code 010****5678}) without leaking user entities.
 */
@Service
@RequiredArgsConstructor
public class IdentityStudentWatermarkProfileProvider implements StudentWatermarkProfileProvider {

    private final UserRepository userRepository;

    @Override
    @Transactional(readOnly = true)
    public Optional<StudentWatermarkProfile> findWatermarkProfile(UUID userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return userRepository.findById(userId)
                .map(user -> new StudentWatermarkProfile(
                        user.getId(),
                        user.getFullName(),
                        PhoneNormalizer.maskSafe(user.getPhone())
                ));
    }
}
