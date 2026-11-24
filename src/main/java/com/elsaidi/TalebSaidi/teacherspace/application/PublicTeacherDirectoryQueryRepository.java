package com.elsaidi.TalebSaidi.teacherspace.application;

import com.elsaidi.TalebSaidi.teacherspace.api.PublicTeacherDirectoryItemView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;

/**
 * Read-only query port for the public teachers directory («أهل العلم»).
 */
public interface PublicTeacherDirectoryQueryRepository {

    Page<PublicTeacherDirectoryItemView> searchActiveTeachers(String subject, String query, Pageable pageable);

    Optional<PublicTeacherDirectoryItemView> findActiveTeacherBySlug(String normalizedSlug);
}
