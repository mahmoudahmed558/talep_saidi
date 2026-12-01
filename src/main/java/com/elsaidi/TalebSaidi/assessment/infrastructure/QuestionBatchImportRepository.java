package com.elsaidi.TalebSaidi.assessment.infrastructure;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionBatchImportRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface QuestionBatchImportRepository extends JpaRepository<QuestionBatchImportRecord, UUID> {

    Optional<QuestionBatchImportRecord> findByTeacherIdAndIdempotencyKey(UUID teacherId, String idempotencyKey);
}
