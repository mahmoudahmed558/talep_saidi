package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Public application-layer gateway inside {@code catalog.application} allowing other modules (e.g. {@code enrollment})
 * to look up course metadata without depending directly on {@code catalog.infrastructure} or JPA entities.
 */
@Service
@RequiredArgsConstructor
public class CourseCatalogGateway {

    private final CourseRepository courseRepository;

    @Transactional(readOnly = true)
    public Optional<CourseSummaryDto> findCourseSummary(UUID courseId) {
        if (courseId == null) {
            return Optional.empty();
        }
        return courseRepository.findById(courseId).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public Map<UUID, CourseSummaryDto> findCoursesSummary(Collection<UUID> courseIds) {
        if (courseIds == null || courseIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return courseRepository.findAllById(courseIds).stream()
                .map(this::toDto)
                .collect(Collectors.toMap(CourseSummaryDto::id, c -> c));
    }

    private CourseSummaryDto toDto(Course c) {
        return new CourseSummaryDto(
                c.getId(),
                c.getTeacherId(),
                c.getTitle(),
                c.getSlug(),
                c.getStatus(),
                c.getCoverKey(),
                c.getGradeLevel(),
                c.getPriceMinor(),
                c.getCurrency()
        );
    }
}
