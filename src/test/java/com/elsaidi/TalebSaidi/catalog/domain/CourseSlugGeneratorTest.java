package com.elsaidi.TalebSaidi.catalog.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CourseSlugGeneratorTest {

    @Test
    @DisplayName("ISS-05A: Arabic titles produce a valid lowercase slug without manual input")
    void arabicTitleProducesValidSlug() {
        String slug = CourseSlugGenerator.baseFromTitle("فيزياء ٣ ثانوي — الباب الأول: التيار الكهربي");
        assertThat(slug).matches("^[a-z0-9]+(?:-[a-z0-9]+)*$");
        assertThat(slug).startsWith("fyzya").hasSizeLessThanOrEqualTo(100);
        assertThat(slug).contains("3");
    }

    @Test
    @DisplayName("ISS-05A: Latin titles are slugified; emoji/symbol-only titles fall back to a stable hash slug")
    void latinAndFallback() {
        assertThat(CourseSlugGenerator.baseFromTitle("Physics 3rd Sec — Chapter #1!")).isEqualTo("physics-3rd-sec-chapter-1");
        String fallback = CourseSlugGenerator.baseFromTitle("🙂🙂");
        assertThat(fallback).startsWith("course-").matches("^[a-z0-9]+(?:-[a-z0-9]+)*$");
        assertThat(CourseSlugGenerator.baseFromTitle("🙂🙂")).isEqualTo(fallback);
    }

    @Test
    @DisplayName("ISS-05A: collisions resolve deterministically with -2, -3 suffixes and never exceed 120 chars")
    void collisionsGetSuffixes() {
        Set<String> taken = new HashSet<>();
        String first = CourseSlugGenerator.uniqueFromTitle("الفيزياء", taken::contains);
        taken.add(first);
        String second = CourseSlugGenerator.uniqueFromTitle("الفيزياء", taken::contains);
        taken.add(second);
        String third = CourseSlugGenerator.uniqueFromTitle("الفيزياء", taken::contains);

        assertThat(second).isEqualTo(first + "-2");
        assertThat(third).isEqualTo(first + "-3");
        assertThat(CourseSlugGenerator.uniqueFromTitle("ا".repeat(300), s -> s.length() > 0 && taken.contains(s)).length())
                .isLessThanOrEqualTo(CourseSlugGenerator.MAX_SLUG_LENGTH);
    }
}
