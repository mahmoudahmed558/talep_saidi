package com.elsaidi.TalebSaidi.catalog.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Strict, fail-closed Content Publishing State Machine shared across Courses, Lessons, and Learning Paths
 * (CAT-006, BR-02, BR-13, final.pdf pp. 20, 61-68).
 *
 * <p>Guarantees:
 * <ul>
 *   <li>Every transition requires a non-null {@code actorId} and {@code occurredAt} timestamp.</li>
 *   <li>{@code APPROVE} and {@code PUBLISH} are strictly separated: content must pass
 *       {@code DRAFT/REJECTED -> PENDING_REVIEW -> APPROVED -> PUBLISHED}.</li>
 *   <li>Direct {@code DRAFT -> PUBLISHED} or {@code PENDING_REVIEW -> PUBLISHED} shortcuts are forbidden.</li>
 *   <li>Moderators can only {@code SUBMIT}; {@code APPROVE}, {@code REJECT}, {@code PUBLISH}, {@code ARCHIVE},
 *       and {@code RESTORE} are strictly restricted to the owning {@code TEACHER}.</li>
 *   <li>{@code REJECT} mandates a non-blank {@code reviewNote}.</li>
 * </ul></p>
 */
public final class ContentPublishingStateMachine {

    private static final Map<CourseStatus, Map<ContentWorkflowAction, CourseStatus>> TRANSITIONS;

    static {
        Map<CourseStatus, Map<ContentWorkflowAction, CourseStatus>> matrix = new EnumMap<>(CourseStatus.class);

        matrix.put(CourseStatus.DRAFT, Map.of(
                ContentWorkflowAction.SUBMIT, CourseStatus.PENDING_REVIEW,
                ContentWorkflowAction.ARCHIVE, CourseStatus.ARCHIVED
        ));

        matrix.put(CourseStatus.PENDING_REVIEW, Map.of(
                ContentWorkflowAction.APPROVE, CourseStatus.APPROVED,
                ContentWorkflowAction.REJECT, CourseStatus.REJECTED,
                ContentWorkflowAction.ARCHIVE, CourseStatus.ARCHIVED
        ));

        matrix.put(CourseStatus.APPROVED, Map.of(
                ContentWorkflowAction.PUBLISH, CourseStatus.PUBLISHED,
                ContentWorkflowAction.ARCHIVE, CourseStatus.ARCHIVED
        ));

        matrix.put(CourseStatus.REJECTED, Map.of(
                ContentWorkflowAction.SUBMIT, CourseStatus.PENDING_REVIEW,
                ContentWorkflowAction.ARCHIVE, CourseStatus.ARCHIVED
        ));

        matrix.put(CourseStatus.PUBLISHED, Map.of(
                ContentWorkflowAction.ARCHIVE, CourseStatus.ARCHIVED
        ));

        matrix.put(CourseStatus.ARCHIVED, Map.of(
                ContentWorkflowAction.RESTORE, CourseStatus.DRAFT
        ));

        TRANSITIONS = Map.copyOf(matrix);
    }

    private static final Set<ContentWorkflowAction> TEACHER_OWNER_ONLY_ACTIONS = Set.of(
            ContentWorkflowAction.APPROVE,
            ContentWorkflowAction.REJECT,
            ContentWorkflowAction.PUBLISH,
            ContentWorkflowAction.ARCHIVE,
            ContentWorkflowAction.RESTORE
    );

    private ContentPublishingStateMachine() {
    }

    /**
     * Checks whether an action is structurally permitted from the given status.
     */
    public static boolean canTransition(CourseStatus currentStatus, ContentWorkflowAction action) {
        if (currentStatus == null || action == null) {
            return false;
        }
        Map<ContentWorkflowAction, CourseStatus> allowed = TRANSITIONS.get(currentStatus);
        return allowed != null && allowed.containsKey(action);
    }

    /**
     * Validates actor role, state transition legality, and required preconditions (e.g. review note on reject),
     * returning an immutable {@link ContentTransitionResult} for entity mutation and review/audit logging.
     */
    public static ContentTransitionResult transition(
            CourseStatus currentStatus,
            ContentWorkflowAction action,
            UUID actorId,
            boolean actorIsTeacherOwner,
            String reviewNote,
            Instant occurredAt,
            ErrorCode invalidStateErrorCode) {

        Objects.requireNonNull(currentStatus, "currentStatus must not be null");
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(actorId, "actorId must not be null for content workflow transition");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null for content workflow transition");
        ErrorCode stateError = Objects.requireNonNull(invalidStateErrorCode, "invalidStateErrorCode must not be null");

        // 1. Actor authority check (BR-02 & BR-13)
        if (TEACHER_OWNER_ONLY_ACTIONS.contains(action) && !actorIsTeacherOwner) {
            if (action == ContentWorkflowAction.APPROVE || action == ContentWorkflowAction.PUBLISH) {
                throw new BusinessException(
                        ErrorCode.MODERATOR_CANNOT_PUBLISH,
                        "Only the owning TEACHER can execute " + action + " (BR-02)"
                );
            }
            throw new BusinessException(
                    ErrorCode.ACCESS_DENIED,
                    "Only the owning TEACHER can execute " + action
            );
        }

        // 2. State transition legality check
        Map<ContentWorkflowAction, CourseStatus> allowed = TRANSITIONS.get(currentStatus);
        if (allowed == null || !allowed.containsKey(action)) {
            throw new BusinessException(
                    stateError,
                    "Illegal content workflow transition: cannot perform " + action + " from status " + currentStatus
            );
        }

        // 3. Action-specific precondition checks
        String normalizedNote = normalizeNote(reviewNote);
        if (action == ContentWorkflowAction.REJECT && normalizedNote == null) {
            throw new BusinessException(
                    ErrorCode.REVIEW_NOTE_REQUIRED,
                    "A non-blank reviewNote is mandatory when rejecting content"
            );
        }

        CourseStatus targetStatus = allowed.get(action);
        return new ContentTransitionResult(
                currentStatus,
                action,
                targetStatus,
                actorId,
                occurredAt,
                normalizedNote
        );
    }

    private static String normalizeNote(String note) {
        if (note == null) {
            return null;
        }
        String trimmed = note.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "reviewNote cannot exceed 2000 characters");
        }
        return trimmed;
    }
}
