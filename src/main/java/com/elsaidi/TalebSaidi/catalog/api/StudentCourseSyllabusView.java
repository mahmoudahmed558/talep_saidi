package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Course syllabus view for student learning navigation (CAT-007, S-03).
 */
public record StudentCourseSyllabusView(
        UUID courseId,
        String title,
        String slug,
        String description,
        CourseGradeLevel gradeLevel,
        String coverKey,
        UUID teacherId,
        String teacherName,
        String teacherSubject,
        boolean enrolled,
        Instant enrollmentExpiresAt,
        List<StudentSectionView> sections
) {
}
