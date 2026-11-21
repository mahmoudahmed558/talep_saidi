package com.elsaidi.TalebSaidi.catalog.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LearningPath & LearningPathCourse Domain Model Tests (CAT-004)")
class LearningPathDomainTest {

    private static final UUID TEACHER_ID = UUID.fromString("01933a10-0000-7000-8000-000000000001");
    private static final UUID CREATOR_ID = UUID.fromString("01933a10-0000-7000-8000-000000000002");
    private static final UUID COURSE_ID = UUID.fromString("01933a10-0000-7000-8000-000000000003");

    @Test
    @DisplayName("Creates draft learning path with valid inputs")
    void createsDraftLearningPathSuccessfully() {
        LearningPath path = LearningPath.createDraft(
                TEACHER_ID,
                CREATOR_ID,
                "مسار التفوق في الفيزياء",
                "مسار متكامل لطلاب الثانوية العامة"
        );

        assertThat(path.getTeacherId()).isEqualTo(TEACHER_ID);
        assertThat(path.getCreatedBy()).isEqualTo(CREATOR_ID);
        assertThat(path.getTitle()).isEqualTo("مسار التفوق في الفيزياء");
        assertThat(path.getDescription()).isEqualTo("مسار متكامل لطلاب الثانوية العامة");
        assertThat(path.getStatus()).isEqualTo(CourseStatus.DRAFT);
        assertThat(path.isPublished()).isFalse();
        assertThat(path.isArchived()).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "  ", "\t", "\n", "a"})
    @DisplayName("Rejects blank or invalid length title on creation")
    void rejectsInvalidTitle(String invalidTitle) {
        assertThatThrownBy(() -> LearningPath.createDraft(TEACHER_ID, CREATOR_ID, invalidTitle, "Valid description"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Updates title and description cleanly")
    void updatesDetailsCleanly() {
        LearningPath path = LearningPath.createDraft(TEACHER_ID, CREATOR_ID, "العنوان الأصلي", "الوصف");
        path.updateDetails("العنوان الجديد المعدل", "الوصف المعدل");

        assertThat(path.getTitle()).isEqualTo("العنوان الجديد المعدل");
        assertThat(path.getDescription()).isEqualTo("الوصف المعدل");
    }

    @Test
    @DisplayName("Transitions through SUBMIT -> APPROVE -> PUBLISH and blocks direct DRAFT -> PUBLISH (CAT-006)")
    void transitionsToPublished() {
        LearningPath path = LearningPath.createDraft(TEACHER_ID, CREATOR_ID, "مسار الفيزياء", null);
        Instant now = Instant.now();

        // Direct DRAFT -> PUBLISH is strictly forbidden (approve separated from publish)
        assertThatThrownBy(() -> path.publish(TEACHER_ID, true, now))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.LEARNING_PATH_STATE_INVALID);

        path.submitForReview(CREATOR_ID, "جاهز للمراجعة", now);
        assertThat(path.getStatus()).isEqualTo(CourseStatus.PENDING_REVIEW);

        path.approve(TEACHER_ID, true, "معتمد", now.plusSeconds(10));
        assertThat(path.getStatus()).isEqualTo(CourseStatus.APPROVED);

        path.publish(TEACHER_ID, true, now.plusSeconds(20));
        assertThat(path.getStatus()).isEqualTo(CourseStatus.PUBLISHED);
        assertThat(path.isPublished()).isTrue();
    }

    @Test
    @DisplayName("Archives and restores learning path to DRAFT (BR-13)")
    void archivesAndRestoresToDraft() {
        LearningPath path = LearningPath.createDraft(TEACHER_ID, CREATOR_ID, "مسار الفيزياء", null);
        path.archive();

        assertThat(path.getStatus()).isEqualTo(CourseStatus.ARCHIVED);
        assertThat(path.isArchived()).isTrue();

        // Modifying archived path directly is forbidden
        assertThatThrownBy(() -> path.updateDetails("تعديل ممنوع", "وصف"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.LEARNING_PATH_STATE_INVALID);

        // Publishing archived path directly is forbidden
        assertThatThrownBy(() -> path.publish(TEACHER_ID, true, Instant.now()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.LEARNING_PATH_STATE_INVALID);

        path.restoreToDraft();
        assertThat(path.getStatus()).isEqualTo(CourseStatus.DRAFT);
        assertThat(path.isArchived()).isFalse();
    }

    @Test
    @DisplayName("Cannot restore a non-archived learning path to draft")
    void cannotRestoreNonArchivedPath() {
        LearningPath path = LearningPath.createDraft(TEACHER_ID, CREATOR_ID, "مسار الفيزياء", null);
        assertThatThrownBy(path::restoreToDraft)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.LEARNING_PATH_STATE_INVALID);
    }

    @Test
    @DisplayName("LearningPathCourse enforces non-negative sort order")
    void learningPathCourseEnforcesSortOrder() {
        UUID pathId = UUID.randomUUID();
        LearningPathCourse item = LearningPathCourse.create(pathId, COURSE_ID, 0);

        assertThat(item.getPathId()).isEqualTo(pathId);
        assertThat(item.getCourseId()).isEqualTo(COURSE_ID);
        assertThat(item.getSortOrder()).isEqualTo(0);

        item.updateSortOrder(5);
        assertThat(item.getSortOrder()).isEqualTo(5);

        assertThatThrownBy(() -> item.updateSortOrder(-1))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> LearningPathCourse.create(pathId, COURSE_ID, -2))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
