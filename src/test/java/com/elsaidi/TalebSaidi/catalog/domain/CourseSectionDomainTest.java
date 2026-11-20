package com.elsaidi.TalebSaidi.catalog.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CourseSectionDomainTest {

    @Test
    @DisplayName("Create section, rename, hide/unhide, reorder, and move across courses")
    void sectionLifecycle_success() {
        UUID course1 = UUID.randomUUID();
        UUID course2 = UUID.randomUUID();

        CourseSection section = CourseSection.create(course1, "  الوحدة الأولى: الحركة  ", 0);
        assertThat(section.getCourseId()).isEqualTo(course1);
        assertThat(section.getTitle()).isEqualTo("الوحدة الأولى: الحركة");
        assertThat(section.getSortOrder()).isZero();
        assertThat(section.isHidden()).isFalse();
        assertThat(section.getCreatedAt()).isNotNull();

        section.rename("الوحدة الأولى المعدلة");
        assertThat(section.getTitle()).isEqualTo("الوحدة الأولى المعدلة");

        section.hide();
        assertThat(section.isHidden()).isTrue();

        section.unhide();
        assertThat(section.isHidden()).isFalse();

        section.updateSortOrder(3);
        assertThat(section.getSortOrder()).isEqualTo(3);

        section.moveToCourse(course2, 1);
        assertThat(section.getCourseId()).isEqualTo(course2);
        assertThat(section.getSortOrder()).isEqualTo(1);
    }

    @Test
    @DisplayName("Blank title or negative sortOrder fail cleanly with VALIDATION_FAILED")
    void invalidSectionFields_failWithValidationFailed() {
        UUID courseId = UUID.randomUUID();

        assertThatThrownBy(() -> CourseSection.create(courseId, "   ", 0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> CourseSection.create(courseId, "Valid", -1))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        CourseSection section = CourseSection.create(courseId, "Valid", 0);
        assertThatThrownBy(() -> section.updateSortOrder(-2))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
