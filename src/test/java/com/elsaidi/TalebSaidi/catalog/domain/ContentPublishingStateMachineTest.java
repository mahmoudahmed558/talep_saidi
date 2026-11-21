package com.elsaidi.TalebSaidi.catalog.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ContentPublishingStateMachine Exhaustive Unit Tests (CAT-006)")
class ContentPublishingStateMachineTest {

    private static final UUID TEACHER_ID = UUID.fromString("01933a10-0000-7000-8000-000000000010");
    private static final UUID MODERATOR_ID = UUID.fromString("01933a10-0000-7000-8000-000000000020");
    private static final Instant NOW = Instant.parse("2026-11-21T12:00:00Z");

    /**
     * Exact set of ALL 10 legal (fromStatus, action) pairs in the 6x6 = 36 state-action matrix.
     */
    private static final Set<String> LEGAL_PAIRS = Set.of(
            "DRAFT:SUBMIT",
            "DRAFT:ARCHIVE",
            "PENDING_REVIEW:APPROVE",
            "PENDING_REVIEW:REJECT",
            "PENDING_REVIEW:ARCHIVE",
            "APPROVED:PUBLISH",
            "APPROVED:ARCHIVE",
            "REJECTED:SUBMIT",
            "REJECTED:ARCHIVE",
            "PUBLISHED:ARCHIVE",
            "ARCHIVED:RESTORE"
    );

    static Stream<Arguments> allThirtySixStateActionPairs() {
        Stream.Builder<Arguments> builder = Stream.builder();
        for (CourseStatus status : CourseStatus.values()) {
            for (ContentWorkflowAction action : ContentWorkflowAction.values()) {
                boolean expectedLegal = LEGAL_PAIRS.contains(status.name() + ":" + action.name());
                builder.add(Arguments.of(status, action, expectedLegal));
            }
        }
        return builder.build();
    }

    @ParameterizedTest(name = "Matrix ({0} --[{1}]--> legal={2})")
    @MethodSource("allThirtySixStateActionPairs")
    @DisplayName("CAT-006 Exhaustive 6x6 State Machine Matrix: every legal transition succeeds and every illegal transition fails closed")
    void exhaustiveStateActionMatrix(CourseStatus from, ContentWorkflowAction action, boolean expectedLegal) {
        assertThat(ContentPublishingStateMachine.canTransition(from, action)).isEqualTo(expectedLegal);

        String note = (action == ContentWorkflowAction.REJECT) ? "يرجى توضيح الأمثلة في الدقيقة 10" : "transition note";

        if (expectedLegal) {
            ContentTransitionResult res = ContentPublishingStateMachine.transition(
                    from, action, TEACHER_ID, true, note, NOW, ErrorCode.COURSE_STATE_INVALID);

            assertThat(res.fromStatus()).isEqualTo(from);
            assertThat(res.action()).isEqualTo(action);
            assertThat(res.actorId()).isEqualTo(TEACHER_ID);
            assertThat(res.occurredAt()).isEqualTo(NOW);
            assertThat(res.toStatus()).isNotNull();
            assertThat(res.toStatus()).isNotEqualTo(from);
        } else {
            assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                    from, action, TEACHER_ID, true, note, NOW, ErrorCode.COURSE_STATE_INVALID))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.COURSE_STATE_INVALID);
        }
    }

    @Test
    @DisplayName("CAT-006: APPROVE and PUBLISH are strictly separated; shortcuts from DRAFT or PENDING_REVIEW to PUBLISHED fail")
    void approveAndPublishStrictlySeparated() {
        // DRAFT -> APPROVED forbidden
        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.DRAFT, ContentWorkflowAction.APPROVE, TEACHER_ID, true, null, NOW, ErrorCode.LESSON_STATE_INVALID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LESSON_STATE_INVALID);

        // DRAFT -> PUBLISHED forbidden
        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.DRAFT, ContentWorkflowAction.PUBLISH, TEACHER_ID, true, null, NOW, ErrorCode.LESSON_STATE_INVALID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LESSON_STATE_INVALID);

        // PENDING_REVIEW -> PUBLISHED forbidden (must APPROVE first)
        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.PENDING_REVIEW, ContentWorkflowAction.PUBLISH, TEACHER_ID, true, null, NOW, ErrorCode.LESSON_STATE_INVALID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LESSON_STATE_INVALID);

        // PENDING_REVIEW -> APPROVED succeeds
        ContentTransitionResult approved = ContentPublishingStateMachine.transition(
                CourseStatus.PENDING_REVIEW, ContentWorkflowAction.APPROVE, TEACHER_ID, true, "معتمد", NOW, ErrorCode.LESSON_STATE_INVALID);
        assertThat(approved.toStatus()).isEqualTo(CourseStatus.APPROVED);

        // APPROVED -> PUBLISHED succeeds
        ContentTransitionResult published = ContentPublishingStateMachine.transition(
                CourseStatus.APPROVED, ContentWorkflowAction.PUBLISH, TEACHER_ID, true, null, NOW.plusSeconds(5), ErrorCode.LESSON_STATE_INVALID);
        assertThat(published.toStatus()).isEqualTo(CourseStatus.PUBLISHED);
    }

    @Test
    @DisplayName("BR-02 & BR-13: Moderator can SUBMIT but is strictly forbidden from APPROVE, PUBLISH, REJECT, ARCHIVE, RESTORE")
    void moderatorRoleRestrictionsEnforced() {
        // Moderator CAN submit
        ContentTransitionResult submitted = ContentPublishingStateMachine.transition(
                CourseStatus.DRAFT, ContentWorkflowAction.SUBMIT, MODERATOR_ID, false, "جاهز", NOW, ErrorCode.COURSE_STATE_INVALID);
        assertThat(submitted.toStatus()).isEqualTo(CourseStatus.PENDING_REVIEW);
        assertThat(submitted.actorId()).isEqualTo(MODERATOR_ID);

        // Moderator CANNOT approve (BIZ-005)
        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.PENDING_REVIEW, ContentWorkflowAction.APPROVE, MODERATOR_ID, false, null, NOW, ErrorCode.COURSE_STATE_INVALID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MODERATOR_CANNOT_PUBLISH);

        // Moderator CANNOT publish (BIZ-005)
        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.APPROVED, ContentWorkflowAction.PUBLISH, MODERATOR_ID, false, null, NOW, ErrorCode.COURSE_STATE_INVALID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MODERATOR_CANNOT_PUBLISH);

        // Moderator CANNOT reject, archive, or restore (SEC-002)
        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.PENDING_REVIEW, ContentWorkflowAction.REJECT, MODERATOR_ID, false, "مرفوض", NOW, ErrorCode.COURSE_STATE_INVALID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ACCESS_DENIED);

        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.DRAFT, ContentWorkflowAction.ARCHIVE, MODERATOR_ID, false, null, NOW, ErrorCode.COURSE_STATE_INVALID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ACCESS_DENIED);

        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.ARCHIVED, ContentWorkflowAction.RESTORE, MODERATOR_ID, false, null, NOW, ErrorCode.COURSE_STATE_INVALID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ACCESS_DENIED);
    }

    @Test
    @DisplayName("CAT-006: REJECT requires non-blank review note")
    void rejectRequiresNonBlankReviewNote() {
        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.PENDING_REVIEW, ContentWorkflowAction.REJECT, TEACHER_ID, true, null, NOW, ErrorCode.COURSE_STATE_INVALID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.REVIEW_NOTE_REQUIRED);

        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.PENDING_REVIEW, ContentWorkflowAction.REJECT, TEACHER_ID, true, "   ", NOW, ErrorCode.COURSE_STATE_INVALID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.REVIEW_NOTE_REQUIRED);
    }

    @ParameterizedTest
    @EnumSource(ContentWorkflowAction.class)
    @DisplayName("CAT-006 DoD: Every transition requires non-null actorId and timestamp")
    void everyTransitionRequiresActorAndTimestamp(ContentWorkflowAction action) {
        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.DRAFT, action, null, true, "note", NOW, ErrorCode.COURSE_STATE_INVALID))
                .isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> ContentPublishingStateMachine.transition(
                CourseStatus.DRAFT, action, TEACHER_ID, true, "note", null, ErrorCode.COURSE_STATE_INVALID))
                .isInstanceOf(NullPointerException.class);
    }
}
