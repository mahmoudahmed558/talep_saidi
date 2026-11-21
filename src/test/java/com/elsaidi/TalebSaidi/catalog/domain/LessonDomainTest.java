package com.elsaidi.TalebSaidi.catalog.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Lesson & LessonAttachment Domain Model Tests (CAT-003, CAT-006)")
class LessonDomainTest {

    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID SECTION_ID = UUID.randomUUID();
    private static final UUID TEACHER_ID = UUID.randomUUID();
    private static final UUID MODERATOR_ID = UUID.randomUUID();
    private static final UUID VIDEO_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-11-21T13:00:00Z");

    @Test
    @DisplayName("Creates DRAFT lesson with explicit freePreview flag, maxViews, and decoupled videoAssetId")
    void createsDraftLessonWithValidFields() {
        Lesson lesson = Lesson.createDraft(
                COURSE_ID, SECTION_ID, MODERATOR_ID,
                "  الدرس الأول: قانون أوم  ",
                "  شرح وتطبيقات  ",
                0, true, 5, VIDEO_ID
        );

        assertThat(lesson.getTitle()).isEqualTo("الدرس الأول: قانون أوم");
        assertThat(lesson.getDescription()).isEqualTo("شرح وتطبيقات");
        assertThat(lesson.getSortOrder()).isZero();
        assertThat(lesson.isFreePreview()).isTrue();
        assertThat(lesson.getMaxViews()).isEqualTo(5);
        assertThat(lesson.getVideoAssetId()).isEqualTo(VIDEO_ID);
        assertThat(lesson.getStatus()).isEqualTo(CourseStatus.DRAFT);
        assertThat(lesson.getDeletedAt()).isNull();
    }

    @Test
    @DisplayName("Rejects invalid title, negative sortOrder, or non-positive maxViews")
    void rejectsInvalidLessonAttributes() {
        assertThatThrownBy(() -> Lesson.createDraft(COURSE_ID, SECTION_ID, TEACHER_ID, " ", null, 0, false, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> Lesson.createDraft(COURSE_ID, SECTION_ID, TEACHER_ID, "Valid", null, -1, false, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> Lesson.createDraft(COURSE_ID, SECTION_ID, TEACHER_ID, "Valid", null, 0, false, 0, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("CAT-003 DoD: Lesson without attached video asset CANNOT be approved or published")
    void lessonWithoutVideoAssetCannotBeApprovedOrPublished() {
        Lesson lesson = Lesson.createDraft(COURSE_ID, SECTION_ID, MODERATOR_ID, "درس بلا فيديو", null, 0, false, null, null);
        lesson.submitForReview(MODERATOR_ID, null, NOW);

        assertThatThrownBy(() -> lesson.approve(TEACHER_ID, true, null, NOW.plusSeconds(10)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LESSON_MEDIA_NOT_READY);
    }

    @Test
    @DisplayName("Full Lesson lifecycle: DRAFT -> SUBMIT -> REJECT -> EDIT -> SUBMIT -> APPROVE -> PUBLISH -> SOFT_DELETE -> RESTORE")
    void fullLessonLifecycleAndSoftDelete() {
        Lesson lesson = Lesson.createDraft(COURSE_ID, SECTION_ID, MODERATOR_ID, "درس أولي", "وصف", 0, false, 3, VIDEO_ID);

        // Submit
        lesson.submitForReview(MODERATOR_ID, "جاهز للمراجعة", NOW);
        assertThat(lesson.getStatus()).isEqualTo(CourseStatus.PENDING_REVIEW);
        assertThat(lesson.getSubmittedBy()).isEqualTo(MODERATOR_ID);
        assertThat(lesson.getSubmittedAt()).isEqualTo(NOW);

        // Editing in PENDING_REVIEW is forbidden
        assertThatThrownBy(() -> lesson.updateDraftDetails("تعديل", null, null, null, false, null, false))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LESSON_STATE_INVALID);

        // Reject with note -> REJECTED
        lesson.reject(TEACHER_ID, true, "أضف مسألتين إضافيتين", NOW.plusSeconds(10));
        assertThat(lesson.getStatus()).isEqualTo(CourseStatus.REJECTED);
        assertThat(lesson.getReviewedBy()).isEqualTo(TEACHER_ID);
        assertThat(lesson.getReviewNote()).isEqualTo("أضف مسألتين إضافيتين");

        // Editable in REJECTED
        lesson.updateDraftDetails("درس محدث بعد المراجعة", null, true, null, true, null, false);
        assertThat(lesson.getTitle()).isEqualTo("درس محدث بعد المراجعة");
        assertThat(lesson.isFreePreview()).isTrue();
        assertThat(lesson.getMaxViews()).isNull();

        // Resubmit -> Approve -> Publish
        lesson.submitForReview(MODERATOR_ID, "تم التعديل", NOW.plusSeconds(20));
        lesson.approve(TEACHER_ID, true, "ممتاز", NOW.plusSeconds(30));
        assertThat(lesson.getStatus()).isEqualTo(CourseStatus.APPROVED);
        assertThat(lesson.getApprovedBy()).isEqualTo(TEACHER_ID);
        assertThat(lesson.getApprovedAt()).isEqualTo(NOW.plusSeconds(30));
        assertThat(lesson.isPublished()).isFalse();

        lesson.publish(TEACHER_ID, true, NOW.plusSeconds(40));
        assertThat(lesson.getStatus()).isEqualTo(CourseStatus.PUBLISHED);
        assertThat(lesson.getPublishedBy()).isEqualTo(TEACHER_ID);
        assertThat(lesson.getPublishedAt()).isEqualTo(NOW.plusSeconds(40));
        assertThat(lesson.isPublished()).isTrue();

        // Soft delete
        lesson.softDelete(TEACHER_ID, true, "تحديث المنهج", NOW.plusSeconds(50));
        assertThat(lesson.getStatus()).isEqualTo(CourseStatus.ARCHIVED);
        assertThat(lesson.isArchived()).isTrue();
        assertThat(lesson.isPublished()).isFalse();
        assertThat(lesson.getDeletedAt()).isEqualTo(NOW.plusSeconds(50));

        // Restore clears approval/publish/delete metadata
        lesson.restoreToDraft(TEACHER_ID, true, "إعادة تفعيل", NOW.plusSeconds(60));
        assertThat(lesson.getStatus()).isEqualTo(CourseStatus.DRAFT);
        assertThat(lesson.getDeletedAt()).isNull();
        assertThat(lesson.getApprovedBy()).isNull();
        assertThat(lesson.getPublishedAt()).isNull();
    }

    @Test
    @DisplayName("LessonAttachment accepts valid PDF/image storage keys and metadata")
    void attachmentAcceptsValidInputs() {
        UUID lessonId = UUID.randomUUID();
        LessonAttachment pdf = LessonAttachment.create(
                lessonId,
                "teachers/t1/lessons/l1/summary.pdf",
                "ملخص-الدرس-الأول.pdf",
                "application/pdf",
                250_000L
        );

        assertThat(pdf.getLessonId()).isEqualTo(lessonId);
        assertThat(pdf.getFileKey()).isEqualTo("teachers/t1/lessons/l1/summary.pdf");
        assertThat(pdf.getContentType()).isEqualTo("application/pdf");
        assertThat(pdf.getSizeBytes()).isEqualTo(250_000L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"../secret.pdf", "/etc/passwd", "https://evil.com/x.pdf", "http://evil.com/x.pdf", "javascript:alert(1)", "a\\b.pdf"})
    @DisplayName("LessonAttachment rejects path traversal and raw URLs in fileKey")
    void attachmentRejectsUnsafeFileKeys(String unsafeKey) {
        assertThatThrownBy(() -> LessonAttachment.create(UUID.randomUUID(), unsafeKey, "file.pdf", "application/pdf", 100))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/html", "application/javascript", "application/x-msdownload", "application/octet-stream"})
    @DisplayName("LessonAttachment rejects dangerous/unsupported MIME content types")
    void attachmentRejectsUnsafeContentTypes(String badType) {
        assertThatThrownBy(() -> LessonAttachment.create(UUID.randomUUID(), "attachments/doc.bin", "doc.bin", badType, 100))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("LessonAttachment rejects negative size or size exceeding 50 MB")
    void attachmentRejectsInvalidSize() {
        assertThatThrownBy(() -> LessonAttachment.create(UUID.randomUUID(), "attachments/doc.pdf", "doc.pdf", "application/pdf", -1))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> LessonAttachment.create(UUID.randomUUID(), "attachments/doc.pdf", "doc.pdf", "application/pdf", LessonAttachment.MAX_SIZE_BYTES + 1))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
