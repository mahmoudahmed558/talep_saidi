package com.elsaidi.TalebSaidi.assessment.application;

import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionView;
import com.elsaidi.TalebSaidi.assessment.api.QuestionView;
import com.elsaidi.TalebSaidi.assessment.api.UpdateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.domain.Question;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionOptionDraft;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionStatus;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.assessment.infrastructure.QuestionRepository;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Application service for teacher-scoped Question Bank CRUD operations (ASM-001, ASM-002, TEN-004).
 *
 * <p><strong>Security invariants:</strong>
 * <ul>
 *   <li>Every operation enforces {@link StaffPermission#QUESTION_WRITE} within the authenticated actor's
 *       server-resolved {@code effectiveTeacherId} (students, support, other teachers, and unauthorized
 *       moderators are strictly denied).</li>
 *   <li>Every query binds {@code app.current_teacher_id} and filters explicitly by {@code teacherId}.</li>
 *   <li>Updates enforce optimistic locking ({@code @Version}) and optional {@code expectedVersion}.</li>
 *   <li>Audit events and logs NEVER record answer keys or option correctness flags.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuestionBankService {

    private final QuestionRepository questionRepository;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;
    private final com.elsaidi.TalebSaidi.media.application.MediaImageStorageService mediaImageStorageService;

    @Transactional
    public QuestionView createQuestion(CreateQuestionRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        AuthenticatedUser actor = requireAuthenticatedActor();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        validateQuestionImageKeyOwnership(effectiveTeacherId, request.imageKey());

        Question question = Question.create(
                effectiveTeacherId,
                actor.userId(),
                request.type(),
                request.prompt(),
                request.imageKey(),
                request.marks(),
                request.explanation(),
                request.explanationPolicy(),
                request.topic(),
                request.subject(),
                request.difficulty(),
                request.tags(),
                toDrafts(request.options())
        );

        Question saved = questionRepository.saveAndFlush(question);
        publishQuestionAudit("QUESTION_CREATED", saved);
        log.info("ASSESSMENT_EVENT=QUESTION_CREATED questionId={} teacherId={} type={} difficulty={} marks={} version={}",
                saved.getId(), effectiveTeacherId, saved.getType(), saved.getDifficulty(), saved.getMarks(), saved.getVersion());
        return toView(saved);
    }

    @Transactional(readOnly = true)
    public QuestionView getQuestion(UUID questionId) {
        Objects.requireNonNull(questionId, "questionId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Question question = findScopedOrThrow(questionId, effectiveTeacherId);
        return toView(question);
    }

    @Transactional(readOnly = true)
    public Page<QuestionView> listQuestions(
            QuestionType type,
            QuestionDifficulty difficulty,
            QuestionStatus status,
            String topic,
            String subject,
            String tag,
            String query,
            Pageable pageable) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        QuestionStatus effectiveStatus = status != null ? status : QuestionStatus.ACTIVE;

        Specification<Question> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("teacherId"), effectiveTeacherId));
            predicates.add(cb.equal(root.get("status"), effectiveStatus));

            if (type != null) {
                predicates.add(cb.equal(root.get("type"), type));
            }
            if (difficulty != null) {
                predicates.add(cb.equal(root.get("difficulty"), difficulty));
            }
            if (topic != null && !topic.isBlank()) {
                String pattern = "%" + topic.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.like(cb.lower(root.get("topic")), pattern));
            }
            if (subject != null && !subject.isBlank()) {
                String pattern = "%" + subject.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.like(cb.lower(root.get("subject")), pattern));
            }
            if (tag != null && !tag.isBlank()) {
                String normalizedTag = tag.trim().toLowerCase(Locale.ROOT);
                predicates.add(cb.isTrue(cb.function(
                        "jsonb_exists",
                        Boolean.class,
                        root.get("tags"),
                        cb.literal(normalizedTag))));
            }
            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                Predicate matchText = cb.like(cb.lower(root.get("text")), pattern);
                Predicate matchTopic = cb.like(cb.lower(cb.coalesce(root.get("topic"), "")), pattern);
                Predicate matchSubject = cb.like(cb.lower(cb.coalesce(root.get("subject"), "")), pattern);
                predicates.add(cb.or(matchText, matchTopic, matchSubject));
            }

            if (cq != null && (cq.getOrderList() == null || cq.getOrderList().isEmpty())) {
                cq.orderBy(cb.desc(root.get("createdAt")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return questionRepository.findAll(spec, pageable).map(this::toView);
    }

    @Transactional
    public QuestionView updateQuestion(UUID questionId, UpdateQuestionRequest request) {
        Objects.requireNonNull(questionId, "questionId must not be null");
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Question question = findScopedOrThrow(questionId, effectiveTeacherId);
        validateQuestionImageKeyOwnership(effectiveTeacherId, request.imageKey());
        if (request.expectedVersion() != null && !Objects.equals(question.getVersion(), request.expectedVersion())) {
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "Question was modified concurrently (expected version " + request.expectedVersion()
                            + ", actual version " + question.getVersion() + ")");
        }

        question.update(
                request.type(),
                request.prompt(),
                request.imageKey(),
                request.marks(),
                request.explanation(),
                request.explanationPolicy(),
                request.topic(),
                request.subject(),
                request.difficulty(),
                request.tags(),
                toDrafts(request.options())
        );

        Question saved = questionRepository.saveAndFlush(question);
        publishQuestionAudit("QUESTION_UPDATED", saved);
        log.info("ASSESSMENT_EVENT=QUESTION_UPDATED questionId={} teacherId={} type={} version={}",
                saved.getId(), effectiveTeacherId, saved.getType(), saved.getVersion());
        return toView(saved);
    }

    @Transactional
    public QuestionView archiveQuestion(UUID questionId) {
        Objects.requireNonNull(questionId, "questionId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Question question = findScopedOrThrow(questionId, effectiveTeacherId);
        question.archive();
        Question saved = questionRepository.saveAndFlush(question);

        publishQuestionAudit("QUESTION_ARCHIVED", saved);
        log.info("ASSESSMENT_EVENT=QUESTION_ARCHIVED questionId={} teacherId={} version={}",
                saved.getId(), effectiveTeacherId, saved.getVersion());
        return toView(saved);
    }

    @Transactional
    public QuestionView restoreQuestion(UUID questionId) {
        Objects.requireNonNull(questionId, "questionId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Question question = findScopedOrThrow(questionId, effectiveTeacherId);
        question.restore();
        Question saved = questionRepository.saveAndFlush(question);

        publishQuestionAudit("QUESTION_RESTORED", saved);
        log.info("ASSESSMENT_EVENT=QUESTION_RESTORED questionId={} teacherId={} version={}",
                saved.getId(), effectiveTeacherId, saved.getVersion());
        return toView(saved);
    }

    /**
     * Internal package-friendly helper for downstream exam/homework assembly (ASM-003..ASM-006).
     */
    @Transactional(readOnly = true)
    public List<Question> findActiveQuestionsForTeacher(UUID teacherId, Collection<UUID> questionIds) {
        if (teacherId == null || questionIds == null || questionIds.isEmpty()) {
            return List.of();
        }
        return questionRepository.findAllByTeacherIdAndStatusAndIdIn(teacherId, QuestionStatus.ACTIVE, questionIds);
    }

    private Question findScopedOrThrow(UUID questionId, UUID effectiveTeacherId) {
        return questionRepository.findByIdAndTeacherId(questionId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.QUESTION_NOT_FOUND, "Question not found"));
    }

    private AuthenticatedUser requireAuthenticatedActor() {
        return teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private void publishQuestionAudit(String action, Question question) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", question.getTeacherId().toString());
        meta.put("type", question.getType().name());
        meta.put("marks", question.getMarks().toPlainString());
        meta.put("difficulty", question.getDifficulty().name());
        meta.put("status", question.getStatus().name());
        meta.put("version", question.getVersion());
        meta.put("optionCount", question.getOptions().size());
        if (question.getTopic() != null) {
            meta.put("topic", question.getTopic());
        }
        if (question.getSubject() != null) {
            meta.put("subject", question.getSubject());
        }
        auditTrailPublisher.publish(action, "QUESTION", question.getId().toString(), meta);
    }

    private static List<QuestionOptionDraft> toDrafts(List<QuestionOptionRequest> options) {
        if (options == null || options.isEmpty()) {
            return List.of();
        }
        return options.stream()
                .map(o -> new QuestionOptionDraft(o.text(), o.correct(), o.sortOrder()))
                .toList();
    }

    @Transactional
    public com.elsaidi.TalebSaidi.assessment.api.QuestionImageUploadView uploadQuestionImage(
            byte[] rawBytes,
            String declaredContentType) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        com.elsaidi.TalebSaidi.media.application.MediaImageStorageService.StoredImageInfo stored =
                mediaImageStorageService.storeRestrictedQuestionImage(effectiveTeacherId, rawBytes, declaredContentType);

        auditTrailPublisher.publish(
                "QUESTION_IMAGE_UPLOADED",
                "QUESTION_IMAGE",
                stored.storageKey(),
                Map.of("teacherId", effectiveTeacherId.toString(), "sizeBytes", stored.sizeBytes())
        );

        return new com.elsaidi.TalebSaidi.assessment.api.QuestionImageUploadView(
                stored.storageKey(),
                stored.url(),
                stored.contentType(),
                stored.width(),
                stored.height(),
                stored.sizeBytes()
        );
    }

    private void validateQuestionImageKeyOwnership(UUID effectiveTeacherId, String imageKey) {
        if (imageKey == null || imageKey.isBlank()) {
            return;
        }
        String trimmed = imageKey.trim();
        if (trimmed.contains("..") || trimmed.contains("\\")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Question image key contains illegal path characters");
        }
        if (trimmed.startsWith("private/")) {
            String requiredPrefix = "private/questions/" + effectiveTeacherId + "/";
            if (!trimmed.startsWith(requiredPrefix)) {
                throw new BusinessException(
                        ErrorCode.TENANT_ACCESS_DENIED,
                        "Question image key does not belong to the authenticated teacher space");
            }
        }
    }

    private QuestionView toView(Question q) {
        List<QuestionOptionView> optionViews = q.getOptions().stream()
                .map(o -> new QuestionOptionView(o.getId(), o.getText(), o.isCorrect(), o.getSortOrder()))
                .toList();
        return new QuestionView(
                q.getId(),
                q.getTeacherId(),
                q.getType(),
                q.getText(),
                q.getImageKey(),
                mediaImageStorageService.resolveImageUrl(q.getImageKey()),
                q.getMarks(),
                q.getExplanation(),
                q.getExplanationPolicy(),
                q.getTopic(),
                q.getSubject(),
                q.getDifficulty(),
                q.getTags(),
                q.getStatus(),
                q.getVersion(),
                q.getCreatedBy(),
                q.getCreatedAt(),
                q.getUpdatedAt(),
                optionViews,
                q.getScoringMetadata()
        );
    }
}
