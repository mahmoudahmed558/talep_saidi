package com.elsaidi.TalebSaidi.assessment.infrastructure;

import com.elsaidi.TalebSaidi.assessment.domain.Question;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface QuestionRepository extends JpaRepository<Question, UUID>, JpaSpecificationExecutor<Question> {

    Optional<Question> findByIdAndTeacherId(UUID id, UUID teacherId);

    List<Question> findAllByTeacherIdAndStatusAndIdIn(UUID teacherId, QuestionStatus status, Collection<UUID> ids);

    long countByTeacherIdAndStatus(UUID teacherId, QuestionStatus status);
}
