package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.api.CourseSectionView;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.api.MoveSectionRequest;
import com.elsaidi.TalebSaidi.catalog.api.ReorderSectionsRequest;
import com.elsaidi.TalebSaidi.catalog.api.UpdateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.domain.CourseSection;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseSectionRepository;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tenant-isolated application service managing ordered {@link CourseSection} entities (CAT-002).
 *
 * <p>Guarantees stable contiguous ordering without unintended duplicate {@code sortOrder} values by
 * locking the parent {@link Course} row ({@code FOR UPDATE}) and leveraging PostgreSQL's deferrable
 * unique constraint {@code ux_section_course_order}.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogSectionService {

    private final CourseRepository courseRepository;
    private final CourseSectionRepository sectionRepository;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;

    @Transactional(readOnly = true)
    public List<CourseSectionView> listSections(UUID courseId) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        courseRepository.findByIdAndTeacherId(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));

        return sectionRepository.findAllByCourseIdOrderBySortOrderAscCreatedAtAsc(courseId).stream()
                .map(this::toView)
                .toList();
    }

    @Transactional
    public CourseSectionView createSection(UUID courseId, CreateSectionRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Course course = lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        List<CourseSection> existing = sectionRepository.findAllByCourseIdOrderBySortOrderAscCreatedAtAsc(course.getId());

        int targetOrder = request.sortOrder() != null ? request.sortOrder() : existing.size();
        if (targetOrder > existing.size()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "sortOrder (" + targetOrder + ") exceeds valid insertion range 0.." + existing.size()
            );
        }

        List<CourseSection> reordered = new ArrayList<>(existing);
        CourseSection created = CourseSection.create(course.getId(), request.title(), targetOrder);
        reordered.add(targetOrder, created);

        // Normalize contiguous 0..N ordering cleanly inside the transaction
        for (int i = 0; i < reordered.size(); i++) {
            reordered.get(i).updateSortOrder(i);
        }
        sectionRepository.saveAllAndFlush(reordered);

        auditTrailPublisher.publish(
                "SECTION_CREATED",
                "COURSE_SECTION",
                created.getId().toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "courseId", course.getId().toString(),
                        "sortOrder", created.getSortOrder()
                )
        );
        return toView(created);
    }

    @Transactional
    public CourseSectionView renameSection(UUID courseId, UUID sectionId, UpdateSectionRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        CourseSection section = sectionRepository.findByIdAndCourseId(sectionId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SECTION_NOT_FOUND));

        section.rename(request.title());
        CourseSection saved = sectionRepository.saveAndFlush(section);

        auditTrailPublisher.publish(
                "SECTION_RENAMED",
                "COURSE_SECTION",
                saved.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString(), "courseId", courseId.toString())
        );
        return toView(saved);
    }

    @Transactional
    public List<CourseSectionView> reorderSections(UUID courseId, ReorderSectionsRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        List<CourseSection> existing = sectionRepository.findAllByCourseIdOrderBySortOrderAscCreatedAtAsc(courseId);

        List<UUID> requestedIds = request.sectionIds();
        Set<UUID> uniqueRequested = new HashSet<>(requestedIds);
        if (uniqueRequested.size() != requestedIds.size()) {
            throw new BusinessException(ErrorCode.SECTION_REORDER_INVALID, "Duplicate section IDs are not allowed");
        }

        Map<UUID, CourseSection> byId = new HashMap<>();
        for (CourseSection sec : existing) {
            byId.put(sec.getId(), sec);
        }

        if (requestedIds.size() != existing.size() || !uniqueRequested.equals(byId.keySet())) {
            throw new BusinessException(
                    ErrorCode.SECTION_REORDER_INVALID,
                    "Reorder list must match exact sections belonging to course " + courseId
            );
        }

        List<CourseSection> updated = new ArrayList<>(requestedIds.size());
        for (int i = 0; i < requestedIds.size(); i++) {
            CourseSection sec = byId.get(requestedIds.get(i));
            sec.updateSortOrder(i);
            updated.add(sec);
        }
        sectionRepository.saveAllAndFlush(updated);

        auditTrailPublisher.publish(
                "SECTIONS_REORDERED",
                "COURSE",
                courseId.toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "sectionCount", updated.size()
                )
        );
        return updated.stream().map(this::toView).toList();
    }

    @Transactional
    public CourseSectionView setSectionVisibility(UUID courseId, UUID sectionId, boolean hidden) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        CourseSection section = sectionRepository.findByIdAndCourseId(sectionId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SECTION_NOT_FOUND));

        if (hidden) {
            section.hide();
        } else {
            section.unhide();
        }
        CourseSection saved = sectionRepository.saveAndFlush(section);

        auditTrailPublisher.publish(
                hidden ? "SECTION_HIDDEN" : "SECTION_UNHIDDEN",
                "COURSE_SECTION",
                saved.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString(), "courseId", courseId.toString())
        );
        return toView(saved);
    }

    /**
     * Moves an empty section strictly between two non-archived courses owned by the SAME teacher.
     * Locks both course rows in deterministic UUID order to prevent database deadlocks.
     */
    @Transactional
    public CourseSectionView moveSection(UUID sourceCourseId, UUID sectionId, MoveSectionRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        UUID targetCourseId = request.targetCourseId();
        if (sourceCourseId.equals(targetCourseId)) {
            lockNonArchivedCourseOrThrow(sourceCourseId, effectiveTeacherId);
            CourseSection current = sectionRepository.findByIdAndCourseId(sectionId, sourceCourseId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.SECTION_NOT_FOUND));
            return toView(current);
        }

        // Lock courses in ascending UUID order to guarantee zero deadlocks under concurrent moves
        UUID firstLockId = sourceCourseId.compareTo(targetCourseId) < 0 ? sourceCourseId : targetCourseId;
        UUID secondLockId = sourceCourseId.compareTo(targetCourseId) < 0 ? targetCourseId : sourceCourseId;
        Course first = lockNonArchivedCourseOrThrow(firstLockId, effectiveTeacherId);
        Course second = lockNonArchivedCourseOrThrow(secondLockId, effectiveTeacherId);

        Course sourceCourse = sourceCourseId.equals(first.getId()) ? first : second;
        Course targetCourse = targetCourseId.equals(first.getId()) ? first : second;

        CourseSection section = sectionRepository.findByIdAndCourseId(sectionId, sourceCourse.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.SECTION_NOT_FOUND));

        if (sectionRepository.hasLinkedLessons(section.getId(), sourceCourse.getId())) {
            throw new BusinessException(
                    ErrorCode.COURSE_STATE_INVALID,
                    "Cannot move section containing existing lessons to another course"
            );
        }

        long targetCount = sectionRepository.countByCourseId(targetCourse.getId());
        section.moveToCourse(targetCourse.getId(), Math.toIntExact(targetCount));
        sectionRepository.saveAndFlush(section);

        // Re-index remaining sections in sourceCourse contiguously 0..M-1
        List<CourseSection> remainingInSource = sectionRepository
                .findAllByCourseIdOrderBySortOrderAscCreatedAtAsc(sourceCourse.getId());
        for (int i = 0; i < remainingInSource.size(); i++) {
            remainingInSource.get(i).updateSortOrder(i);
        }
        sectionRepository.saveAllAndFlush(remainingInSource);

        auditTrailPublisher.publish(
                "SECTION_MOVED",
                "COURSE_SECTION",
                section.getId().toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "sourceCourseId", sourceCourse.getId().toString(),
                        "targetCourseId", targetCourse.getId().toString()
                )
        );
        return toView(section);
    }

    private Course lockNonArchivedCourseOrThrow(UUID courseId, UUID teacherId) {
        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, teacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        if (course.isArchived()) {
            throw new BusinessException(ErrorCode.COURSE_STATE_INVALID, "Cannot modify sections of an ARCHIVED course");
        }
        return course;
    }

    private CourseSectionView toView(CourseSection s) {
        return new CourseSectionView(
                s.getId(),
                s.getCourseId(),
                s.getTitle(),
                s.getSortOrder(),
                s.isHidden(),
                s.getCreatedAt()
        );
    }
}
