package com.elsaidi.TalebSaidi.assessment.application;

import com.elsaidi.TalebSaidi.assessment.api.BatchCreateQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.BatchCreateQuestionsResponse;
import com.elsaidi.TalebSaidi.assessment.api.BatchQuestionItemRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionGroupRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionGroupView;
import com.elsaidi.TalebSaidi.assessment.api.QuestionImageUploadView;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionView;
import com.elsaidi.TalebSaidi.assessment.api.QuestionView;
import com.elsaidi.TalebSaidi.assessment.api.UpdateQuestionGroupRequest;
import com.elsaidi.TalebSaidi.assessment.api.UpdateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.domain.Question;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionBatchImportRecord;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionGroup;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionOptionDraft;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionStatus;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.assessment.infrastructure.QuestionBatchImportRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.QuestionGroupRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.QuestionRepository;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.media.application.MediaImageStorageService;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Application service for teacher-scoped Question Bank CRUD, Question Groups, and atomic idempotent
 * bulk creation (ASM-001, ASM-002, TEN-004, Wave 06 ISS-06).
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
    private final QuestionGroupRepository questionGroupRepository;
    private final QuestionBatchImportRepository questionBatchImportRepository;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;
    private final MediaImageStorageService mediaImageStorageService;
    private final AppProperties appProperties;

    // ==================== Question Group Operations (Wave 06 — ISS-06) ====================

    @Transactional
    public QuestionGroupView createQuestionGroup(CreateQuestionGroupRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        AuthenticatedUser actor = requireAuthenticatedActor();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        QuestionGroup group = QuestionGroup.create(
                effectiveTeacherId,
                actor.userId(),
                request.name(),
                request.tag(),
                request.topic(),
                request.defaultType(),
                request.defaultDifficulty(),
                request.defaultMarks()
        );

        QuestionGroup saved = questionGroupRepository.saveAndFlush(group);
        publishGroupAudit("QUESTION_GROUP_CREATED", saved);
        log.info("ASSESSMENT_EVENT=QUESTION_GROUP_CREATED groupId={} teacherId={} defaultType={} defaultDifficulty={} defaultMarks={}",
                saved.getId(), effectiveTeacherId, saved.getDefaultType(), saved.getDefaultDifficulty(), saved.getDefaultMarks());
        return toGroupView(saved, 0L);
    }

    @Transactional(readOnly = true)
    public Page<QuestionGroupView> listQuestionGroups(
            QuestionStatus status,
            String tag,
            String query,
            Pageable pageable) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        QuestionStatus effectiveStatus = status != null ? status : QuestionStatus.ACTIVE;

        Specification<QuestionGroup> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("teacherId"), effectiveTeacherId));
            predicates.add(cb.equal(root.get("status"), effectiveStatus));

            if (tag != null && !tag.isBlank()) {
                String normalizedTag = tag.trim().toLowerCase(Locale.ROOT);
                predicates.add(cb.equal(cb.lower(cb.coalesce(root.get("tag"), "")), normalizedTag));
            }
            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                Predicate matchName = cb.like(cb.lower(root.get("name")), pattern);
                Predicate matchTopic = cb.like(cb.lower(cb.coalesce(root.get("topic"), "")), pattern);
                Predicate matchTag = cb.like(cb.lower(cb.coalesce(root.get("tag"), "")), pattern);
                predicates.add(cb.or(matchName, matchTopic, matchTag));
            }

            if (cq != null && (cq.getOrderList() == null || cq.getOrderList().isEmpty())) {
                cq.orderBy(cb.desc(root.get("createdAt")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<QuestionGroup> page = questionGroupRepository.findAll(spec, pageable);
        if (page.isEmpty()) {
            return Page.empty(pageable);
        }

        List<UUID> groupIds = page.getContent().stream().map(QuestionGroup::getId).toList();
        Map<UUID, Long> activeCounts = new LinkedHashMap<>();
        for (Object[] row : questionRepository.countGroupedByGroupIdAndStatus(
                effectiveTeacherId, groupIds, QuestionStatus.ACTIVE)) {
            activeCounts.put((UUID) row[0], ((Number) row[1]).longValue());
        }

        return page.map(g -> toGroupView(g, activeCounts.getOrDefault(g.getId(), 0L)));
    }

    @Transactional(readOnly = true)
    public QuestionGroupView getQuestionGroup(UUID groupId) {
        Objects.requireNonNull(groupId, "groupId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        QuestionGroup group = findScopedGroupOrThrow(groupId, effectiveTeacherId);
        long activeCount = questionRepository.countByTeacherIdAndGroupIdAndStatus(
                effectiveTeacherId, group.getId(), QuestionStatus.ACTIVE);
        return toGroupView(group, activeCount);
    }

    @Transactional
    public QuestionGroupView updateQuestionGroup(UUID groupId, UpdateQuestionGroupRequest request) {
        Objects.requireNonNull(groupId, "groupId must not be null");
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        QuestionGroup group = findScopedGroupOrThrow(groupId, effectiveTeacherId);
        if (request.expectedVersion() != null && !Objects.equals(group.getVersion(), request.expectedVersion())) {
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "Question group was modified concurrently (expected version " + request.expectedVersion()
                            + ", actual version " + group.getVersion() + ")");
        }

        group.update(
                request.name(),
                request.tag(),
                request.topic(),
                request.defaultType(),
                request.defaultDifficulty(),
                request.defaultMarks()
        );

        QuestionGroup saved = questionGroupRepository.saveAndFlush(group);
        publishGroupAudit("QUESTION_GROUP_UPDATED", saved);
        long activeCount = questionRepository.countByTeacherIdAndGroupIdAndStatus(
                effectiveTeacherId, saved.getId(), QuestionStatus.ACTIVE);
        return toGroupView(saved, activeCount);
    }

    @Transactional
    public QuestionGroupView archiveQuestionGroup(UUID groupId, boolean archiveQuestions) {
        Objects.requireNonNull(groupId, "groupId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        QuestionGroup group = findScopedGroupOrThrow(groupId, effectiveTeacherId);
        group.archive();
        QuestionGroup saved = questionGroupRepository.saveAndFlush(group);

        if (archiveQuestions) {
            List<Question> activeQuestions = questionRepository.findAllByTeacherIdAndGroupIdAndStatusOrderByCreatedAtAsc(
                    effectiveTeacherId, groupId, QuestionStatus.ACTIVE);
            for (Question q : activeQuestions) {
                q.archive();
            }
            if (!activeQuestions.isEmpty()) {
                questionRepository.saveAllAndFlush(activeQuestions);
            }
        }

        publishGroupAudit("QUESTION_GROUP_ARCHIVED", saved);
        long activeCount = questionRepository.countByTeacherIdAndGroupIdAndStatus(
                effectiveTeacherId, saved.getId(), QuestionStatus.ACTIVE);
        return toGroupView(saved, activeCount);
    }

    @Transactional
    public QuestionGroupView restoreQuestionGroup(UUID groupId) {
        Objects.requireNonNull(groupId, "groupId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        QuestionGroup group = findScopedGroupOrThrow(groupId, effectiveTeacherId);
        group.restore();
        QuestionGroup saved = questionGroupRepository.saveAndFlush(group);

        publishGroupAudit("QUESTION_GROUP_RESTORED", saved);
        long activeCount = questionRepository.countByTeacherIdAndGroupIdAndStatus(
                effectiveTeacherId, saved.getId(), QuestionStatus.ACTIVE);
        return toGroupView(saved, activeCount);
    }

    // ==================== Atomic Idempotent Batch Creation (Wave 06 — ISS-06) ====================

    @Transactional
    public BatchCreateQuestionsResponse batchCreateQuestions(
            BatchCreateQuestionsRequest request,
            String headerIdempotencyKey) {
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        AuthenticatedUser actor = requireAuthenticatedActor();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        String resolvedKey = normalizeIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        if (resolvedKey != null) {
            var existingRecordOpt = questionBatchImportRepository.findByTeacherIdAndIdempotencyKey(
                    effectiveTeacherId, resolvedKey);
            if (existingRecordOpt.isPresent()) {
                QuestionBatchImportRecord existingRecord = existingRecordOpt.get();
                QuestionGroupView replayGroupView = null;
                Map<UUID, String> groupNames = new LinkedHashMap<>();
                if (existingRecord.getGroupId() != null) {
                    QuestionGroup g = questionGroupRepository.findByIdAndTeacherId(
                            existingRecord.getGroupId(), effectiveTeacherId).orElse(null);
                    if (g != null) {
                        long activeCount = questionRepository.countByTeacherIdAndGroupIdAndStatus(
                                effectiveTeacherId, g.getId(), QuestionStatus.ACTIVE);
                        replayGroupView = toGroupView(g, activeCount);
                        groupNames.put(g.getId(), g.getName());
                    }
                }
                Map<UUID, Question> byId = questionRepository.findAllByTeacherIdAndIdIn(
                                effectiveTeacherId, existingRecord.getQuestionIds())
                        .stream()
                        .collect(Collectors.toMap(Question::getId, q -> q));
                List<QuestionView> orderedViews = existingRecord.getQuestionIds().stream()
                        .map(byId::get)
                        .filter(Objects::nonNull)
                        .map(q -> toView(q, q.getGroupId() != null ? groupNames.get(q.getGroupId()) : null))
                        .toList();
                log.info("ASSESSMENT_EVENT=QUESTIONS_BATCH_IDEMPOTENT_REPLAY teacherId={} key={} count={}",
                        effectiveTeacherId, resolvedKey, orderedViews.size());
                return new BatchCreateQuestionsResponse(true, resolvedKey, replayGroupView, orderedViews);
            }
        }

        if (request.items() == null || request.items().isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Batch items must not be empty");
        }

        int maxBatch = Math.max(1, appProperties.getQuestionImport().getMaxQuestionsPerBatch());
        if (request.items().size() > maxBatch) {
            throw new BusinessException(
                    ErrorCode.QUESTION_BATCH_LIMIT_EXCEEDED,
                    "Question batch size (" + request.items().size() + ") exceeds maximum allowed (" + maxBatch + ")");
        }

        if (request.existingGroupId() != null && request.newGroup() != null) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Specify either existingGroupId or newGroup, not both");
        }

        QuestionGroup targetGroup = null;
        if (request.existingGroupId() != null) {
            targetGroup = resolveActiveOwnedGroupForReference(request.existingGroupId(), effectiveTeacherId);
        } else if (request.newGroup() != null) {
            CreateQuestionGroupRequest ng = request.newGroup();
            targetGroup = questionGroupRepository.saveAndFlush(QuestionGroup.create(
                    effectiveTeacherId,
                    actor.userId(),
                    ng.name(),
                    ng.tag(),
                    ng.topic(),
                    ng.defaultType(),
                    ng.defaultDifficulty(),
                    ng.defaultMarks()
            ));
        }

        UUID targetGroupId = targetGroup != null ? targetGroup.getId() : null;
        String targetGroupName = targetGroup != null ? targetGroup.getName() : null;

        List<Question> toSave = new ArrayList<>(request.items().size());
        for (int idx = 0; idx < request.items().size(); idx++) {
            BatchQuestionItemRequest item = request.items().get(idx);
            if (item == null) {
                throw new BusinessException(
                        ErrorCode.QUESTION_VALIDATION_FAILED,
                        "Question item at index " + idx + " must not be null");
            }
            validateQuestionImageKeyOwnership(effectiveTeacherId, item.imageKey());

            QuestionType effectiveType = item.type() != null
                    ? item.type()
                    : (targetGroup != null ? targetGroup.getDefaultType() : request.defaultType());
            QuestionDifficulty effectiveDifficulty = item.difficulty() != null
                    ? item.difficulty()
                    : (targetGroup != null
                            ? targetGroup.getDefaultDifficulty()
                            : (request.defaultDifficulty() != null ? request.defaultDifficulty() : QuestionDifficulty.MEDIUM));
            BigDecimal effectiveMarks = item.marks() != null
                    ? item.marks()
                    : (targetGroup != null ? targetGroup.getDefaultMarks() : request.defaultMarks());
            String effectiveTopic = (item.topic() != null && !item.topic().isBlank())
                    ? item.topic()
                    : (targetGroup != null && targetGroup.getTopic() != null
                            ? targetGroup.getTopic()
                            : request.defaultTopic());
            List<String> effectiveTags = resolveEffectiveTags(
                    item.tags(),
                    request.defaultTags(),
                    targetGroup != null ? targetGroup.getTag() : null
            );

            Question created = Question.create(
                    effectiveTeacherId,
                    actor.userId(),
                    targetGroupId,
                    effectiveType,
                    item.prompt(),
                    item.imageKey(),
                    effectiveMarks,
                    item.explanation(),
                    item.explanationPolicy(),
                    effectiveTopic,
                    item.subject(),
                    effectiveDifficulty,
                    effectiveTags,
                    toDrafts(item.options())
            );
            toSave.add(created);
        }

        List<Question> savedQuestions = questionRepository.saveAllAndFlush(toSave);
        List<UUID> savedIds = savedQuestions.stream().map(Question::getId).toList();

        if (resolvedKey != null) {
            QuestionBatchImportRecord importRecord = QuestionBatchImportRecord.create(
                    effectiveTeacherId,
                    resolvedKey,
                    targetGroupId,
                    savedIds,
                    actor.userId()
            );
            questionBatchImportRepository.saveAndFlush(importRecord);
        }

        QuestionGroupView groupView = null;
        if (targetGroup != null) {
            long activeCount = questionRepository.countByTeacherIdAndGroupIdAndStatus(
                    effectiveTeacherId, targetGroup.getId(), QuestionStatus.ACTIVE);
            groupView = toGroupView(targetGroup, activeCount);
        }

        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("teacherId", effectiveTeacherId.toString());
        auditMeta.put("count", savedQuestions.size());
        if (targetGroupId != null) {
            auditMeta.put("groupId", targetGroupId.toString());
        }
        if (resolvedKey != null) {
            auditMeta.put("idempotencyKey", resolvedKey);
        }
        auditTrailPublisher.publish(
                "QUESTIONS_BATCH_CREATED",
                targetGroupId != null ? "QUESTION_GROUP" : "QUESTION_BATCH",
                targetGroupId != null ? targetGroupId.toString() : savedIds.getFirst().toString(),
                auditMeta
        );
        log.info("ASSESSMENT_EVENT=QUESTIONS_BATCH_CREATED teacherId={} groupId={} count={}",
                effectiveTeacherId, targetGroupId, savedQuestions.size());

        List<QuestionView> views = savedQuestions.stream()
                .map(q -> toView(q, targetGroupName))
                .toList();
        return new BatchCreateQuestionsResponse(false, resolvedKey, groupView, views);
    }

    // ==================== Single Question CRUD Operations ====================

    @Transactional
    public QuestionView createQuestion(CreateQuestionRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        AuthenticatedUser actor = requireAuthenticatedActor();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        validateQuestionImageKeyOwnership(effectiveTeacherId, request.imageKey());

        QuestionGroup targetGroup = null;
        if (request.groupId() != null) {
            targetGroup = resolveActiveOwnedGroupForReference(request.groupId(), effectiveTeacherId);
        }

        String effectiveTopic = (request.topic() != null && !request.topic().isBlank())
                ? request.topic()
                : (targetGroup != null ? targetGroup.getTopic() : null);
        List<String> effectiveTags = resolveEffectiveTags(
                request.tags(),
                null,
                targetGroup != null ? targetGroup.getTag() : null
        );

        Question question = Question.create(
                effectiveTeacherId,
                actor.userId(),
                targetGroup != null ? targetGroup.getId() : null,
                request.type(),
                request.prompt(),
                request.imageKey(),
                request.marks(),
                request.explanation(),
                request.explanationPolicy(),
                effectiveTopic,
                request.subject(),
                request.difficulty(),
                effectiveTags,
                toDrafts(request.options())
        );

        Question saved = questionRepository.saveAndFlush(question);
        publishQuestionAudit("QUESTION_CREATED", saved);
        log.info("ASSESSMENT_EVENT=QUESTION_CREATED questionId={} teacherId={} groupId={} type={} difficulty={} marks={} version={}",
                saved.getId(), effectiveTeacherId, saved.getGroupId(), saved.getType(), saved.getDifficulty(), saved.getMarks(), saved.getVersion());
        return toView(saved, targetGroup != null ? targetGroup.getName() : null);
    }

    @Transactional(readOnly = true)
    public QuestionView getQuestion(UUID questionId) {
        Objects.requireNonNull(questionId, "questionId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Question question = findScopedOrThrow(questionId, effectiveTeacherId);
        String groupName = resolveGroupName(effectiveTeacherId, question.getGroupId());
        return toView(question, groupName);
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
        return listQuestions(type, difficulty, status, topic, subject, tag, query, null, pageable);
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
            UUID groupId,
            Pageable pageable) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        if (groupId != null) {
            resolveOwnedGroupForReference(groupId, effectiveTeacherId);
        }

        QuestionStatus effectiveStatus = status != null ? status : QuestionStatus.ACTIVE;

        Specification<Question> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("teacherId"), effectiveTeacherId));
            predicates.add(cb.equal(root.get("status"), effectiveStatus));

            if (groupId != null) {
                predicates.add(cb.equal(root.get("groupId"), groupId));
            }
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

        Page<Question> page = questionRepository.findAll(spec, pageable);
        if (page.isEmpty()) {
            return Page.empty(pageable);
        }

        Set<UUID> groupIds = page.getContent().stream()
                .map(Question::getGroupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> groupNamesById = groupIds.isEmpty()
                ? Map.of()
                : questionGroupRepository.findAllByTeacherIdAndIdIn(effectiveTeacherId, groupIds)
                        .stream()
                        .collect(Collectors.toMap(QuestionGroup::getId, QuestionGroup::getName));

        return page.map(q -> toView(q, q.getGroupId() != null ? groupNamesById.get(q.getGroupId()) : null));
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

        if (Boolean.TRUE.equals(request.detachGroup())) {
            question.assignGroup(null);
        } else if (request.groupId() != null) {
            QuestionGroup targetGroup = resolveActiveOwnedGroupForReference(request.groupId(), effectiveTeacherId);
            question.assignGroup(targetGroup.getId());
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
        return toView(saved, resolveGroupName(effectiveTeacherId, saved.getGroupId()));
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
        return toView(saved, resolveGroupName(effectiveTeacherId, saved.getGroupId()));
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
        return toView(saved, resolveGroupName(effectiveTeacherId, saved.getGroupId()));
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

    @Transactional
    public QuestionImageUploadView uploadQuestionImage(
            byte[] rawBytes,
            String declaredContentType) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        MediaImageStorageService.StoredImageInfo stored =
                mediaImageStorageService.storeRestrictedQuestionImage(effectiveTeacherId, rawBytes, declaredContentType);

        auditTrailPublisher.publish(
                "QUESTION_IMAGE_UPLOADED",
                "QUESTION_IMAGE",
                stored.storageKey(),
                Map.of("teacherId", effectiveTeacherId.toString(), "sizeBytes", stored.sizeBytes())
        );

        return new QuestionImageUploadView(
                stored.storageKey(),
                stored.url(),
                stored.contentType(),
                stored.width(),
                stored.height(),
                stored.sizeBytes()
        );
    }

    // ==================== Private Scoped Helpers ====================

    private Question findScopedOrThrow(UUID questionId, UUID effectiveTeacherId) {
        return questionRepository.findByIdAndTeacherId(questionId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.QUESTION_NOT_FOUND, "Question not found"));
    }

    private QuestionGroup findScopedGroupOrThrow(UUID groupId, UUID effectiveTeacherId) {
        return questionGroupRepository.findByIdAndTeacherId(groupId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.QUESTION_GROUP_NOT_FOUND, "Question group not found"));
    }

    private QuestionGroup resolveOwnedGroupForReference(UUID groupId, UUID effectiveTeacherId) {
        QuestionGroup group = questionGroupRepository.findById(groupId)
                .orElseThrow(() -> new BusinessException(ErrorCode.QUESTION_GROUP_NOT_FOUND, "Question group not found"));
        if (!group.getTeacherId().equals(effectiveTeacherId)) {
            throw new BusinessException(
                    ErrorCode.TENANT_ACCESS_DENIED,
                    "Question group does not belong to the authenticated teacher space");
        }
        return group;
    }

    private QuestionGroup resolveActiveOwnedGroupForReference(UUID groupId, UUID effectiveTeacherId) {
        QuestionGroup group = resolveOwnedGroupForReference(groupId, effectiveTeacherId);
        if (group.getStatus() != QuestionStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.QUESTION_GROUP_STATE_INVALID,
                    "Archived question groups cannot receive new questions; restore the group first");
        }
        return group;
    }

    private String resolveGroupName(UUID effectiveTeacherId, UUID groupId) {
        if (groupId == null) {
            return null;
        }
        return questionGroupRepository.findByIdAndTeacherId(groupId, effectiveTeacherId)
                .map(QuestionGroup::getName)
                .orElse(null);
    }

    private static String normalizeIdempotencyKey(String headerKey, String bodyKey) {
        String candidate = (headerKey != null && !headerKey.isBlank()) ? headerKey : bodyKey;
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        String trimmed = candidate.trim();
        if (trimmed.length() > QuestionBatchImportRecord.MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Idempotency-Key must not exceed " + QuestionBatchImportRecord.MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        return trimmed;
    }

    private static List<String> resolveEffectiveTags(
            List<String> itemTags,
            List<String> defaultTags,
            String groupTag) {
        Set<String> combined = new LinkedHashSet<>();
        List<String> base = (itemTags != null && !itemTags.isEmpty()) ? itemTags : defaultTags;
        if (base != null) {
            for (String t : base) {
                if (t != null && !t.isBlank() && combined.size() < Question.MAX_TAGS) {
                    combined.add(t.trim());
                }
            }
        }
        if (groupTag != null && !groupTag.isBlank() && combined.size() < Question.MAX_TAGS) {
            combined.add(groupTag.trim());
        }
        return new ArrayList<>(combined);
    }

    private AuthenticatedUser requireAuthenticatedActor() {
        return teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private void publishQuestionAudit(String action, Question question) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", question.getTeacherId().toString());
        if (question.getGroupId() != null) {
            meta.put("groupId", question.getGroupId().toString());
        }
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

    private void publishGroupAudit(String action, QuestionGroup group) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", group.getTeacherId().toString());
        meta.put("name", group.getName());
        meta.put("defaultType", group.getDefaultType().name());
        meta.put("defaultDifficulty", group.getDefaultDifficulty().name());
        meta.put("defaultMarks", group.getDefaultMarks().toPlainString());
        meta.put("status", group.getStatus().name());
        meta.put("version", group.getVersion());
        if (group.getTag() != null) {
            meta.put("tag", group.getTag());
        }
        auditTrailPublisher.publish(action, "QUESTION_GROUP", group.getId().toString(), meta);
    }

    private static List<QuestionOptionDraft> toDrafts(List<QuestionOptionRequest> options) {
        if (options == null || options.isEmpty()) {
            return List.of();
        }
        return options.stream()
                .map(o -> new QuestionOptionDraft(o.text(), o.correct(), o.sortOrder()))
                .toList();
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

    private QuestionGroupView toGroupView(QuestionGroup g, long activeCount) {
        return new QuestionGroupView(
                g.getId(),
                g.getTeacherId(),
                g.getName(),
                g.getTag(),
                g.getTopic(),
                g.getDefaultType(),
                g.getDefaultDifficulty(),
                g.getDefaultMarks(),
                g.getStatus(),
                activeCount,
                g.getVersion(),
                g.getCreatedBy(),
                g.getCreatedAt(),
                g.getUpdatedAt()
        );
    }

    private QuestionView toView(Question q, String groupName) {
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
                q.getScoringMetadata(),
                q.getGroupId(),
                groupName
        );
    }
}
