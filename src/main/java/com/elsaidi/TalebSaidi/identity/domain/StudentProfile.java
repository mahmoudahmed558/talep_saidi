package com.elsaidi.TalebSaidi.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;
import java.util.UUID;

/**
 * 1:1 student academic and geographic profile mapped to {@code student_profiles}.
 * Deleted immediately on account deletion to comply with D-012 / Egyptian Law 151/2020.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "student_profiles")
public class StudentProfile {

    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "grade_level", nullable = false, length = 20)
    private GradeLevel gradeLevel;

    @Column(name = "governorate", nullable = false, length = 40)
    private String governorate;

    @Column(name = "parent_phone", length = 20)
    private String parentPhone;

    StudentProfile(User user, GradeLevel gradeLevel, String governorate, String parentPhone) {
        this.user = Objects.requireNonNull(user, "user must not be null");
        this.userId = user.getId();
        this.gradeLevel = Objects.requireNonNull(gradeLevel, "gradeLevel must not be null");
        this.governorate = validateGovernorate(governorate);
        this.parentPhone = (parentPhone == null || parentPhone.isBlank()) ? null : PhoneNormalizer.normalize(parentPhone);
    }

    public void updateAcademicDetails(GradeLevel gradeLevel, String governorate, String parentPhone) {
        if (gradeLevel != null) {
            this.gradeLevel = gradeLevel;
        }
        if (governorate != null && !governorate.isBlank()) {
            this.governorate = validateGovernorate(governorate);
        }
        if (parentPhone != null) {
            this.parentPhone = parentPhone.isBlank() ? null : PhoneNormalizer.normalize(parentPhone);
        }
    }

    private static String validateGovernorate(String gov) {
        if (gov == null || gov.isBlank()) {
            throw new IllegalArgumentException("governorate must not be blank");
        }
        return gov.trim();
    }
}
