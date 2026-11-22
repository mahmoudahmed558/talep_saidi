package com.elsaidi.TalebSaidi.assessment.infrastructure;

import com.elsaidi.TalebSaidi.assessment.domain.Exam;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ExamRepository extends JpaRepository<Exam, UUID>, JpaSpecificationExecutor<Exam> {

    Optional<Exam> findByIdAndTeacherId(UUID id, UUID teacherId);

    Optional<Exam> findByIdAndCourseIdAndStatus(UUID id, UUID courseId, ExamStatus status);

    List<Exam> findAllByCourseIdAndLessonIdAndKindAndStatusOrderByCreatedAtAsc(
            UUID courseId,
            UUID lessonId,
            ExamKind kind,
            ExamStatus status);

    List<Exam> findAllByCourseIdAndStatusOrderByCreatedAtDesc(UUID courseId, ExamStatus status);

    List<Exam> findAllByCourseIdAndKindAndStatusOrderByCreatedAtDesc(
            UUID courseId,
            ExamKind kind,
            ExamStatus status);
}
