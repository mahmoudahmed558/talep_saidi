package com.elsaidi.TalebSaidi.catalog.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CourseDomainTest {

    @Test
    @DisplayName("Create draft course normalizes slug, defaults currency to EGP and price to 0, and sets DRAFT")
    void createDraft_defaultsAndNormalization_success() {
        UUID teacherId = UUID.randomUUID();
        UUID creatorId = UUID.randomUUID();

        Course course = Course.createDraft(
                teacherId,
                creatorId,
                "  الميكانيكا للصف الثالث الثانوي  ",
                "  Mechanics-Sec3-2026 ",
                "  شرح وتدريب شامل ",
                CourseGradeLevel.SEC_3,
                "covers/mech.png",
                null,
                null
        );

        assertThat(course.getTeacherId()).isEqualTo(teacherId);
        assertThat(course.getCreatedBy()).isEqualTo(creatorId);
        assertThat(course.getTitle()).isEqualTo("الميكانيكا للصف الثالث الثانوي");
        assertThat(course.getSlug()).isEqualTo("mechanics-sec3-2026");
        assertThat(course.getDescription()).isEqualTo("شرح وتدريب شامل");
        assertThat(course.getGradeLevel()).isEqualTo(CourseGradeLevel.SEC_3);
        assertThat(course.getCoverKey()).isEqualTo("covers/mech.png");
        assertThat(course.getPriceMinor()).isZero();
        assertThat(course.getCurrency()).isEqualTo("EGP");
        assertThat(course.getStatus()).isEqualTo(CourseStatus.DRAFT);
        assertThat(course.getApprovedBy()).isNull();
        assertThat(course.getPublishedAt()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "a", "bad slug", "bad--slug", "-start", "end-", "bad_slug"})
    @DisplayName("Invalid slug formats fail closed with VALIDATION_FAILED")
    void invalidSlug_throwsValidationFailed(String badSlug) {
        assertThatThrownBy(() -> Course.createDraft(
                UUID.randomUUID(), UUID.randomUUID(), "Valid Course", badSlug, null, CourseGradeLevel.SEC_1, null, 0, "EGP"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Blank title, negative price, or invalid currency code throw VALIDATION_FAILED")
    void invalidCourseFields_throwValidationFailed() {
        UUID t = UUID.randomUUID();
        assertThatThrownBy(() -> Course.createDraft(t, t, "  ", "valid-slug", null, CourseGradeLevel.SEC_1, null, 0, "EGP"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> Course.createDraft(t, t, "Physics", "valid-slug", null, CourseGradeLevel.SEC_1, null, -50, "EGP"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> Course.createDraft(t, t, "Physics", "valid-slug", null, CourseGradeLevel.SEC_1, null, 1000, "EG"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Update draft details works in DRAFT and rejects ARCHIVED courses")
    void updateArchiveAndRestore_lifecycleRules() {
        UUID t = UUID.randomUUID();
        Course course = Course.createDraft(
                t, t, "الكيمياء العضوية", "organic-chem", "وصف أولي", CourseGradeLevel.SEC_3, null, 15000, "egp");

        assertThat(course.getCurrency()).isEqualTo("EGP");

        course.updateDraftDetails("الكيمياء العضوية المحدثة", "organic-chem-v2", "وصف جديد", CourseGradeLevel.SEC_2, "cover/new.jpg", 20000, "USD");
        assertThat(course.getTitle()).isEqualTo("الكيمياء العضوية المحدثة");
        assertThat(course.getSlug()).isEqualTo("organic-chem-v2");
        assertThat(course.getGradeLevel()).isEqualTo(CourseGradeLevel.SEC_2);
        assertThat(course.getPriceMinor()).isEqualTo(20000);
        assertThat(course.getCurrency()).isEqualTo("USD");

        course.archive();
        assertThat(course.isArchived()).isTrue();
        assertThat(course.getStatus()).isEqualTo(CourseStatus.ARCHIVED);

        assertThatThrownBy(() -> course.updateDraftDetails("Blocked", null, null, null, null, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.COURSE_STATE_INVALID);

        course.restoreToDraft();
        assertThat(course.getStatus()).isEqualTo(CourseStatus.DRAFT);
        assertThat(course.isArchived()).isFalse();

        assertThatThrownBy(course::restoreToDraft)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.COURSE_STATE_INVALID);
    }
}
