package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateCourseRequest(
        @Size(max = 200, message = "Course title cannot exceed 200 characters")
        String title,

        @Size(min = 2, max = 120, message = "Course slug must be between 2 and 120 characters")
        @Pattern(regexp = "^[a-z0-9]+(?:-[a-z0-9]+)*$", message = "Course slug must contain only lowercase alphanumeric characters and single hyphens")
        String slug,

        String description,

        CourseGradeLevel gradeLevel,

        @Size(max = 300, message = "coverKey cannot exceed 300 characters")
        String coverKey,

        @Min(value = 0, message = "priceMinor cannot be negative")
        Integer priceMinor,

        @Size(min = 3, max = 3, message = "currency must be a 3-letter ISO code")
        String currency,

        Long version
) {
    public UpdateCourseRequest(
            String title,
            String slug,
            String description,
            CourseGradeLevel gradeLevel,
            String coverKey,
            Integer priceMinor,
            String currency) {
        this(title, slug, description, gradeLevel, coverKey, priceMinor, currency, null);
    }
}
