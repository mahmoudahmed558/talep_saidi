package com.elsaidi.TalebSaidi.assessment.infrastructure;

import com.elsaidi.TalebSaidi.assessment.domain.ExamAttempt;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for {@link ExamAttempt} backed by {@code exam_attempts} (V004, V006, V015).
 */
@Repository
public interface ExamAttemptRepository extends JpaRepository<ExamAttempt, UUID> {

    Optional<ExamAttempt> findByExamIdAndStudentIdAndIdempotencyKey(
            UUID examId,
            UUID studentId,
            String idempotencyKey);

    Optional<ExamAttempt> findByExamIdAndStudentIdAndStatus(
            UUID examId,
            UUID studentId,
            ExamAttemptStatus status);

    Optional<ExamAttempt> findByIdAndExamIdAndStudentId(
            UUID id,
            UUID examId,
            UUID studentId);

    List<ExamAttempt> findAllByExamIdAndStudentIdOrderByAttemptNoDesc(
            UUID examId,
            UUID studentId);

    int countByExamIdAndStudentId(UUID examId, UUID studentId);

    int countByExamIdAndStudentIdAndStatusIn(
            UUID examId,
            UUID studentId,
            Collection<ExamAttemptStatus> statuses);

    @Query("SELECT COALESCE(MAX(a.attemptNo), 0) FROM ExamAttempt a WHERE a.examId = :examId AND a.studentId = :studentId")
    int findMaxAttemptNo(@Param("examId") UUID examId, @Param("studentId") UUID studentId);
}
