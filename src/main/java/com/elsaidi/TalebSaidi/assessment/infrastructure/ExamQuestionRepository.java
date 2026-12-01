package com.elsaidi.TalebSaidi.assessment.infrastructure;

import com.elsaidi.TalebSaidi.assessment.domain.ExamQuestion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Spring Data JPA repository for frozen assessment question snapshots (V004, V006, ASM-005, ASM-006).
 */
public interface ExamQuestionRepository extends JpaRepository<ExamQuestion, Long> {

    List<ExamQuestion> findAllByExamIdOrderBySortOrderAsc(UUID examId);

    Optional<ExamQuestion> findByIdAndExamId(Long id, UUID examId);

    long countByExamId(UUID examId);

    @Query("SELECT eq.examId, COUNT(eq) FROM ExamQuestion eq WHERE eq.examId IN :examIds GROUP BY eq.examId")
    List<Object[]> countGroupedByExamId(@Param("examIds") Collection<UUID> examIds);

    @Query("SELECT eq.sourceQuestionId FROM ExamQuestion eq WHERE eq.examId = :examId AND eq.sourceQuestionId IS NOT NULL")
    Set<UUID> findSourceQuestionIdsByExamId(@Param("examId") UUID examId);

    @Query("SELECT COALESCE(SUM(eq.marks), 0) FROM ExamQuestion eq WHERE eq.examId = :examId")
    BigDecimal sumMarksByExamId(@Param("examId") UUID examId);
}
