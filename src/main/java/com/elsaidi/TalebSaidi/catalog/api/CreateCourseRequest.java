package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateCourseRequest(
        @NotBlank(message = "Course title must not be blank")
        @Size(max = 200, message = "Course title cannot exceed 200 characters")
        String title,

        /**
         * Optional. When omitted or blank, the backend generates a stable tenant-unique slug from the title
         * (Arabic titles are transliterated). When supplied it must be a valid lowercase slug.
         */
        @Size(max = 120, message = "Course slug cannot exceed 120 characters")
        @Pattern(regexp = "^$|^[a-z0-9]+(?:-[a-z0-9]+)*$", message = "Course slug must contain only lowercase alphanumeric characters and single hyphens")
        String slug,

        String description,

        @NotNull(message = "gradeLevel must not be null")
        CourseGradeLevel gradeLevel,

        @Size(max = 300, message = "coverKey cannot exceed 300 characters")
        String coverKey,

        @Min(value = 0, message = "priceMinor cannot be negative")
        Integer priceMinor,

        @Size(min = 3, max = 3, message = "currency must be a 3-letter ISO code")
        String currency
) {
}
