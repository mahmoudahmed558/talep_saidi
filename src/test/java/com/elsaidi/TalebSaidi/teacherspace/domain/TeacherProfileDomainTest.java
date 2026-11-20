package com.elsaidi.TalebSaidi.teacherspace.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TeacherProfileDomainTest {

    @Test
    @DisplayName("Successfully create teacher profile with valid values and default limits")
    void createProfile_withDefaults_success() {
        UUID teacherId = UUID.randomUUID();
        TeacherProfile profile = TeacherProfile.create(
                teacherId,
                "أ. محمد أحمد",
                "mr-mohamed-physics",
                "فيزياء",
                "مدرس أول فيزياء للثانوية العامة",
                null,
                null
        );

        assertThat(profile.getUserId()).isEqualTo(teacherId);
        assertThat(profile.getDisplayName()).isEqualTo("أ. محمد أحمد");
        assertThat(profile.getSlug()).isEqualTo("mr-mohamed-physics");
        assertThat(profile.getSubject()).isEqualTo("فيزياء");
        assertThat(profile.getBio()).isEqualTo("مدرس أول فيزياء للثانوية العامة");
        assertThat(profile.getStatus()).isEqualTo(TeacherStatus.ACTIVE);
        assertThat(profile.isActive()).isTrue();
        assertThat(profile.getMaxStudents()).isEqualTo(TeacherProfile.DEFAULT_MAX_STUDENTS);
        assertThat(profile.getMaxStaff()).isEqualTo(TeacherProfile.DEFAULT_MAX_STAFF);
        assertThat(profile.getMaxVideoAssets()).isEqualTo(TeacherProfile.DEFAULT_MAX_VIDEO_ASSETS);
        assertThat(profile.getMaxVideoMinutes()).isEqualTo(TeacherProfile.DEFAULT_MAX_VIDEO_MINUTES);
        assertThat(profile.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("Slug normalization converts uppercase to lowercase and trims spaces")
    void slugNormalization_convertsToLowercaseAndTrims() {
        UUID teacherId = UUID.randomUUID();
        TeacherProfile profile = TeacherProfile.create(
                teacherId,
                "Mr Ahmed",
                "  Mr-Ahmed-Math  ",
                "رياضيات",
                null,
                5000,
                5
        );

        assertThat(profile.getSlug()).isEqualTo("mr-ahmed-math");
        assertThat(profile.getMaxStudents()).isEqualTo(5000);
        assertThat(profile.getMaxStaff()).isEqualTo(5);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "a", "slug with spaces", "mr_ahmed", "mr--ahmed", "-leading-hyphen", "trailing-hyphen-"})
    @DisplayName("Invalid slug format throws BusinessException with VALIDATION_FAILED")
    void invalidSlug_throwsValidationFailed(String invalidSlug) {
        UUID teacherId = UUID.randomUUID();
        assertThatThrownBy(() -> TeacherProfile.create(
                teacherId,
                "أستاذ أحمد",
                invalidSlug,
                "كيمياء",
                null,
                100,
                2
        ))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Blank display name throws BusinessException")
    void blankDisplayName_throwsValidationFailed() {
        UUID teacherId = UUID.randomUUID();
        assertThatThrownBy(() -> TeacherProfile.create(
                teacherId,
                "   ",
                "valid-slug",
                "كيمياء",
                null,
                100,
                2
        ))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Blank subject throws BusinessException")
    void blankSubject_throwsValidationFailed() {
        UUID teacherId = UUID.randomUUID();
        assertThatThrownBy(() -> TeacherProfile.create(
                teacherId,
                "أستاذ أحمد",
                "valid-slug",
                "  ",
                null,
                100,
                2
        ))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Invalid maxStudents (<=0) or maxStaff (<0) throws BusinessException")
    void invalidLimits_throwsValidationFailed() {
        UUID teacherId = UUID.randomUUID();
        assertThatThrownBy(() -> TeacherProfile.create(teacherId, "أستاذ أحمد", "valid-slug", "عربي", null, 0, 5))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> TeacherProfile.create(teacherId, "أستاذ أحمد", "valid-slug", "عربي", null, 100, -1))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Lifecycle status transitions: suspend, activate, updateProfile, updateLimits")
    void lifecycleAndUpdates_success() {
        UUID teacherId = UUID.randomUUID();
        TeacherProfile profile = TeacherProfile.create(
                teacherId,
                "أستاذ أحمد",
                "mr-ahmed",
                "تاريخ",
                "نبذة أولية",
                1000,
                3
        );

        assertThat(profile.isActive()).isTrue();

        profile.suspend();
        assertThat(profile.getStatus()).isEqualTo(TeacherStatus.SUSPENDED);
        assertThat(profile.isActive()).isFalse();

        profile.activate();
        assertThat(profile.getStatus()).isEqualTo(TeacherStatus.ACTIVE);
        assertThat(profile.isActive()).isTrue();

        profile.updateProfile("د. أحمد علي", "تاريخ وجغرافيا", "نبذة محدثة");
        assertThat(profile.getDisplayName()).isEqualTo("د. أحمد علي");
        assertThat(profile.getSubject()).isEqualTo("تاريخ وجغرافيا");
        assertThat(profile.getBio()).isEqualTo("نبذة محدثة");

        profile.updateLimits(30000, 15, 1200, 24000);
        assertThat(profile.getMaxStudents()).isEqualTo(30000);
        assertThat(profile.getMaxStaff()).isEqualTo(15);
        assertThat(profile.getMaxVideoAssets()).isEqualTo(1200);
        assertThat(profile.getMaxVideoMinutes()).isEqualTo(24000);

        assertThatThrownBy(() -> profile.updateLimits(30000, 15, -1, 100))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> profile.updateLimits(30000, 15, 10, -5))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
