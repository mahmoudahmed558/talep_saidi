package com.elsaidi.TalebSaidi.assessment.infrastructure;

import com.elsaidi.TalebSaidi.assessment.domain.AttemptAnswer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Spring Data JPA repository for structured submitted answers ({@code attempt_answers}, V004, ASM-012).
 */
@Repository
public interface AttemptAnswerRepository extends JpaRepository<AttemptAnswer, Long> {

    List<AttemptAnswer> findAllByAttemptIdOrderByIdAsc(UUID attemptId);

    long countByAttemptId(UUID attemptId);
}
